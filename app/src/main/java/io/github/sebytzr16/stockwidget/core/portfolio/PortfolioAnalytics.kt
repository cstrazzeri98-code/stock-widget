package io.github.sebytzr16.stockwidget.core.portfolio

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.dividends.Drip
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.ledger.LedgerPosition
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.applyLedgerTrade
import io.github.sebytzr16.stockwidget.core.ledger.ledgerPositions
import io.github.sebytzr16.stockwidget.core.ledger.resolvedLedgerTransactions
import io.github.sebytzr16.stockwidget.core.tools.SplitEvent
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneOffset

/** One holding with every figure the dashboard can derive, or null when unavailable. */
data class HoldingAnalytics(
    val symbol: String,
    /** Major currency of the position's cost basis (pence become pounds). */
    val currency: String,
    val quantity: BigDecimal,
    val averageCost: BigDecimal?,
    /** Latest price in major units, e.g. pence divided by 100. */
    val price: BigDecimal?,
    val marketValue: BigDecimal?,
    val costBasis: BigDecimal?,
    val unrealized: BigDecimal?,
    val dayChange: BigDecimal?,
    val allocationPercent: BigDecimal?,
    val containsEstimates: Boolean,
    val hasInconsistency: Boolean,
    /** Yahoo instrument type, blank when unknown. */
    val assetType: String,
    /** Yahoo exchange code, blank when unknown. */
    val exchange: String,
    val sector: String = "",
    val country: String = "",
    val sectorWeights: List<Fundamentals.SectorWeight> = emptyList(),
    val stockWeight: Double? = null,
)

/** Portfolio totals in the home currency. Partial sums are still shown, but flagged. */
data class PortfolioAnalyticsSummary(
    val currency: String,
    val marketValue: BigDecimal?,
    val dailyChange: BigDecimal?,
    val invested: BigDecimal?,
    val netContributions: BigDecimal?,
    val realizedGain: BigDecimal?,
    val unrealizedGain: BigDecimal?,
    val dividends: BigDecimal?,
    val fees: BigDecimal?,
    val holdings: List<HoldingAnalytics>,
    val missingPrices: List<String>,
    val missingFx: List<String>,
    val containsEstimates: Boolean,
    val hasInconsistencies: Boolean,
    val dailyChangeComplete: Boolean,
    val contributionsComplete: Boolean,
    /** False when a realized/dividend/fee amount had no exchange rate, so the flows are unknown. */
    val flowsComplete: Boolean,
) {
    val complete: Boolean
        get() = missingPrices.isEmpty() && missingFx.isEmpty() && contributionsComplete && flowsComplete
}

enum class AllocationDimension { ASSET, CURRENCY, ASSET_TYPE, EXCHANGE, SECTOR, COUNTRY }

data class AllocationSlice(
    val key: String,
    val value: BigDecimal,
    val percent: BigDecimal,
    val colorIndex: Int,
    /** Symbols inside this slice, for the Other drill-down. */
    val symbols: List<String>,
)

data class AllocationResult(
    val dimension: AllocationDimension,
    val slices: List<AllocationSlice>,
    val otherSymbols: List<String>,
    val unknownSymbols: List<String>,
    val missingSymbols: List<String>,
    val total: BigDecimal?,
)

data class PortfolioHistoryPoint(
    val date: LocalDate,
    val marketValue: BigDecimal?,
    val contributions: BigDecimal?,
    val complete: Boolean,
    /** Dividends less fees paid. Null if FX or an unpriced position adjustment obscures the day's cash. */
    val netInvestmentCash: BigDecimal? = BigDecimal.ZERO,
)

data class PortfolioHistory(
    val points: List<PortfolioHistoryPoint>,
    /** True when a price or exchange rate was missing for at least one day or holding. */
    val partial: Boolean,
    /** The chart's value series is measured in money. */
    val timeWeighted: Boolean = false,
    val performance: PortfolioPerformance = PortfolioPerformance(),
)

/**
 * Pure portfolio maths for the dashboard. Money uses BigDecimal; unknown values are null and
 * never silently become zero. Amounts are converted into [home] with the cached FX rates, and
 * a missing rate or price is reported so the UI can mark the totals partial.
 */
object PortfolioAnalytics {

    const val OTHER_KEY = "__other__"
    const val UNKNOWN_KEY = "__unknown__"

    private val HUNDRED = BigDecimal.valueOf(100)
    private val THREE = BigDecimal.valueOf(3)
    private val MC = MathContext.DECIMAL128

    /** Palette slots for allocation colors; the UI maps them to theme-aware colors. */
    const val COLOR_COUNT = 12

    fun summary(
        transactions: List<Transaction>,
        quotes: Map<String, Quote>,
        fx: Map<String, Double>,
        home: String,
        fundamentals: Map<String, Fundamentals> = emptyMap(),
    ): PortfolioAnalyticsSummary {
        val trades = transactions.map { it.withMigratedQuoteUnit(quotes[it.symbol]?.currency.orEmpty()) }
        val positions = ledgerPositions(trades)
        val missingPrices = linkedSetOf<String>()
        val missingFx = linkedSetOf<String>()
        var marketValue: BigDecimal? = null
        var dailyChange: BigDecimal? = null
        var dailyChangeComplete = true
        var invested: BigDecimal? = null
        var unrealized: BigDecimal? = BigDecimal.ZERO
        var unrealizedComplete = true
        var realized: BigDecimal? = BigDecimal.ZERO
        var dividends: BigDecimal? = BigDecimal.ZERO
        var fees: BigDecimal? = BigDecimal.ZERO
        var flowsComplete = true
        var containsEstimates = false
        var hasInconsistencies = false

        fun addFlows(position: LedgerPosition) {
            val values = flowTotals(position, fx, home, missingFx)
            if (values == null) {
                flowsComplete = false
                realized = null
                dividends = null
                fees = null
            } else {
                realized = realized?.add(values.realized)
                dividends = dividends?.add(values.dividends)
                fees = fees?.add(values.standaloneFees)
            }
        }

        val rows = positions.mapNotNull { (symbol, position) ->
            if (position.quantity.signum() <= 0) {
                addFlows(position)
                containsEstimates = containsEstimates || position.containsEstimates
                hasInconsistencies = hasInconsistencies || position.hasInconsistency
                return@mapNotNull null
            }
            val quote = quotes[symbol]
            val quoteMajor = quote?.let { Currencies.unit(it.currency).major }.orEmpty()
            val costCurrency = position.currency
            val priceMajor = quote?.takeIf { it.hasPrice }?.let { q ->
                BigDecimal.valueOf(q.price).multiply(factor(q.currency))
            }
            // Prices and day changes are in the quote's own currency; only the cost uses the
            // recorded transaction currency (the editor allows them to differ).
            val quoteCurrency = quoteMajor.ifBlank { costCurrency }
            val quoteFx = quoteCurrency.takeIf { it.isNotBlank() }?.let { rate(fx, it, home) }
            val costFx = costCurrency.takeIf { it.isNotBlank() }?.let { rate(fx, it, home) }
            if (priceMajor == null) missingPrices += symbol
            if (priceMajor != null && quoteFx == null) missingFx += symbol
            if (position.investedAmount.signum() != 0 && costFx == null) missingFx += symbol

            val value = priceMajor?.let { price -> quoteFx?.let { price.multiply(position.quantity).multiply(it) } }
            val cost = if (position.investedAmount.signum() == 0) BigDecimal.ZERO
            else costFx?.let { position.investedAmount.multiply(it) }
            val change = quote?.change?.takeIf { it.isFinite() }?.let { delta ->
                val q = quote ?: return@let null
                val changeRate = quoteFx ?: return@let null
                BigDecimal.valueOf(delta).multiply(factor(q.currency))
                    .multiply(position.quantity).multiply(changeRate)
            }
            if (quote?.change == null || change == null) dailyChangeComplete = false

            value?.let { marketValue = (marketValue ?: BigDecimal.ZERO).add(it) }
            change?.let { dailyChange = (dailyChange ?: BigDecimal.ZERO).add(it) }
            cost?.let { invested = (invested ?: BigDecimal.ZERO).add(it) }
            val gain = if (value != null && cost != null) value.subtract(cost) else null
            if (gain == null) unrealizedComplete = false else unrealized = unrealized?.add(gain)
            addFlows(position)
            containsEstimates = containsEstimates || position.containsEstimates
            hasInconsistencies = hasInconsistencies || position.hasInconsistency
            HoldingAnalytics(
                symbol = symbol,
                currency = costCurrency,
                quantity = position.quantity,
                averageCost = position.averageCost,
                price = priceMajor,
                marketValue = value,
                costBasis = cost,
                unrealized = gain,
                dayChange = change,
                allocationPercent = null,
                containsEstimates = position.containsEstimates,
                hasInconsistency = position.hasInconsistency,
                assetType = quote?.type.orEmpty(),
                exchange = quote?.exchange.orEmpty(),
                sector = fundamentals[symbol]?.company?.sector.orEmpty().trim(),
                country = fundamentals[symbol]?.company?.country.orEmpty().trim(),
                sectorWeights = fundamentals[symbol]?.etf?.sectorWeights.orEmpty(),
                stockWeight = fundamentals[symbol]?.etf?.stockWeight,
            )
        }.sortedByDescending { it.marketValue ?: BigDecimal.valueOf(-1) }

        val knownValue = marketValue
        val rowsWithShare = if (knownValue != null && knownValue.signum() > 0) {
            rows.map { row ->
                row.copy(allocationPercent = row.marketValue?.multiply(HUNDRED)?.divide(knownValue, MC))
            }
        } else rows

        val (contributions, contributionsComplete) = netContributions(resolvedLedgerTransactions(trades)) { currency, _ ->
            rate(fx, currency, home)
        }

        return PortfolioAnalyticsSummary(
            currency = home,
            marketValue = marketValue,
            dailyChange = dailyChange,
            invested = invested,
            netContributions = contributions,
            // Never subtract the complete cost from a value that silently omits unpriced rows.
            unrealizedGain = if (unrealizedComplete && rows.isNotEmpty()) unrealized else null,
            realizedGain = realized,
            dividends = dividends,
            fees = fees,
            holdings = rowsWithShare,
            missingPrices = missingPrices.toList(),
            missingFx = missingFx.toList(),
            containsEstimates = containsEstimates,
            hasInconsistencies = hasInconsistencies,
            dailyChangeComplete = dailyChangeComplete,
            contributionsComplete = contributionsComplete,
            flowsComplete = flowsComplete,
        )
    }

    /**
     * Groups known market values by [dimension]. Slices below [thresholdPercent] go into one
     * Other slice with a drill-down list; a blank key always gets its own Unknown bucket.
     */
    fun allocation(
        holdings: List<HoldingAnalytics>,
        dimension: AllocationDimension,
        thresholdPercent: BigDecimal = THREE,
    ): AllocationResult {
        val priced = holdings.filter { it.marketValue != null && it.marketValue.signum() > 0 }
        val missing = holdings.filter { it.marketValue == null }.map { it.symbol }
        val total = priced.mapNotNull { it.marketValue }.fold(BigDecimal.ZERO, BigDecimal::add)
            .takeIf { it.signum() > 0 }
        if (total == null) {
            return AllocationResult(dimension, emptyList(), emptyList(), emptyList(), missing, null)
        }
        val grouped = linkedMapOf<String, Pair<BigDecimal, MutableSet<String>>>()
        for (holding in priced) {
            val value = holding.marketValue ?: continue
            val key = when (dimension) {
                AllocationDimension.ASSET -> holding.symbol
                AllocationDimension.CURRENCY -> holding.currency.ifBlank { UNKNOWN_KEY }
                AllocationDimension.ASSET_TYPE -> holding.assetType.ifBlank { UNKNOWN_KEY }
                AllocationDimension.EXCHANGE -> holding.exchange.ifBlank { UNKNOWN_KEY }
                AllocationDimension.SECTOR -> sectorName(holding.sector)
                AllocationDimension.COUNTRY -> holding.country.ifBlank { UNKNOWN_KEY }
            }
            val exposures = if (dimension == AllocationDimension.SECTOR && holding.sectorWeights.isNotEmpty()) {
                sectorExposures(holding, value)
            } else emptyList()
            for ((groupKey, amount) in exposures.ifEmpty { listOf(key to value) }) {
                if (amount.signum() <= 0) continue
                val (subtotal, symbols) = grouped[groupKey] ?: (BigDecimal.ZERO to linkedSetOf())
                symbols += holding.symbol
                grouped[groupKey] = subtotal.add(amount) to symbols
            }
        }
        val raw = grouped.map { (key, pair) ->
            AllocationSlice(
                key = key,
                value = pair.first,
                percent = pair.first.multiply(HUNDRED).divide(total, MC),
                colorIndex = 0,
                symbols = pair.second.toList(),
            )
        }.sortedWith(compareBy<AllocationSlice> { it.key == UNKNOWN_KEY }
            .thenByDescending { it.value })
        val small = raw.filter { it.key != UNKNOWN_KEY && (it.key == OTHER_KEY || it.percent < thresholdPercent) }
        val otherSymbols = small.flatMap { it.symbols }.distinct()
        val normal = raw.filter { it.key != UNKNOWN_KEY && it !in small }
        val unknown = raw.filter { it.key == UNKNOWN_KEY }
        val other = if (small.isNotEmpty()) {
            val value = small.fold(BigDecimal.ZERO) { sum, slice -> sum.add(slice.value) }
            AllocationSlice(OTHER_KEY, value, value.multiply(HUNDRED).divide(total, MC), 0, otherSymbols)
        } else null
        val ordered = normal + listOfNotNull(other) + unknown
        val colors = stableColorIndices(ordered.map { it.key })
        return AllocationResult(
            dimension = dimension,
            slices = ordered.map { it.copy(colorIndex = colors.getValue(it.key)) },
            otherSymbols = otherSymbols,
            unknownSymbols = unknown.flatMap { it.symbols },
            missingSymbols = missing,
            total = total,
        )
    }

    private fun sectorName(raw: String): String {
        val key = raw.trim().lowercase().replace('_', ' ')
        return when (key) {
            "", "unknown", "unclassified", "n/a" -> UNKNOWN_KEY
            "other" -> OTHER_KEY
            "realestate" -> "Real Estate"
            else -> key.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
        }
    }

    private fun sectorExposures(holding: HoldingAnalytics, value: BigDecimal): List<Pair<String, BigDecimal>> {
        val weights = holding.sectorWeights.mapNotNull { row ->
            val weight = row.weight?.takeIf { it.isFinite() && it > 0.0 && it <= 1.0 } ?: return@mapNotNull null
            sectorName(row.sector) to BigDecimal.valueOf(weight)
        }
        if (weights.isEmpty()) return emptyList()
        val stockWeight = holding.stockWeight?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?.let(BigDecimal::valueOf) ?: BigDecimal.ONE
        val equityValue = value * stockWeight
        val sum = weights.fold(BigDecimal.ZERO) { total, row -> total + row.second }
        var remainder = equityValue
        val exposures = weights.mapIndexed { index, (key, weight) ->
            val amount = when {
                sum <= BigDecimal.ONE -> equityValue * weight
                index == weights.lastIndex -> remainder
                else -> (equityValue * weight).divide(sum, MC).min(remainder)
            }
            remainder -= amount
            key to amount
        }
        val unknown = value - equityValue + remainder
        return if (unknown.signum() > 0) exposures + (UNKNOWN_KEY to unknown) else exposures
    }

    /**
     * Rebuilds a daily value series from the ledger and cached daily closes. A symbol keeps its
     * last known close on days without a bar; a day without any usable price is left null and
     * marks the series partial. Contributions are the same net cash flow the summary reports.
     * Performance uses every daily point before the chart series is downsampled.
     */
    fun history(
        transactions: List<Transaction>,
        closes: Map<String, List<PricePoint>>,
        quotes: Map<String, Quote>,
        fx: Map<String, List<PricePoint>>,
        home: String,
        from: LocalDate,
        to: LocalDate,
        maxPoints: Int = 120,
        chartCurrency: Map<String, String> = emptyMap(),
        chartSplits: Map<String, List<SplitEvent>> = emptyMap(),
        now: Long = System.currentTimeMillis(),
        provisionalLastBars: Map<String, Long> = emptyMap(),
        liveFx: Map<String, Double> = emptyMap(),
    ): PortfolioHistory {
        if (from > to) return PortfolioHistory(emptyList(), partial = false)
        // Chart bars are in the series' own quote currency (e.g. GBp). The live quote is only a
        // fallback for older callers that do not carry it, so the pence factor cannot be lost.
        fun rawCurrency(symbol: String) = chartCurrency[symbol].orEmpty().ifBlank { quotes[symbol]?.currency.orEmpty() }
        val active = resolvedLedgerTransactions(transactions).map {
            it.withMigratedQuoteUnit(quotes[it.symbol]?.currency.orEmpty().ifBlank { rawCurrency(it.symbol) })
        }
        val byDate = closes.mapValues { (_, points) -> datedPrices(points) }
        val fxByDate = fx.mapValues { (_, points) -> datedPrices(points) }
        val homeMajor = Currencies.unit(home).major
        val today = utcDate(now)
        fun rateOn(currency: String, date: LocalDate): BigDecimal? = when (currency) {
            "" -> null
            homeMajor -> BigDecimal.ONE
            else -> priceOn(fxByDate[currency].orEmpty(), date)?.price?.let(BigDecimal::valueOf)
        }
        val tradesBySymbol = active.groupBy { it.symbol }
        val splitsBySymbol = chartSplits.mapValues { (symbol, splits) ->
            reconcileSplits(splits, tradesBySymbol[symbol].orEmpty())
        }
        val splitAdjustmentIds = splitsBySymbol.values.flatten().mapNotNullTo(hashSetOf()) { it.adjustmentId }
        val unresolvedSplitDates = splitsBySymbol.values.flatten().filterNot { it.matched }.mapTo(hashSetOf()) { it.date }
        val byTradeDate = active.groupBy { utcDate(it.tradeTime) }
        val upto = active.filterTo(mutableListOf()) { utcDate(it.tradeTime) < from }
        var positions = ledgerPositions(upto)
        var (contributions, contributionsComplete) = netContributions(upto, ::rateOn)
        var partial = false
        val points = ArrayList<PortfolioHistoryPoint>()
        var date = from
        while (!date.isAfter(to)) {
            val trades = byTradeDate[date].orEmpty()
            var obscuredCash = date in unresolvedSplitDates
            if (trades.isNotEmpty()) {
                upto.addAll(trades)
                positions = ledgerPositions(upto)
                val adjustments = trades.filter {
                    it.type == TransactionType.POSITION_ADJUSTMENT && it.id !in splitAdjustmentIds
                }
                if (adjustments.isNotEmpty() && date > from) {
                    // A manual share edit has no recorded purchase or sale proceeds.
                    val withoutEdits = ledgerPositions(upto.filterNot { it in adjustments })
                    obscuredCash = obscuredCash || adjustments.any { trade ->
                        val actual = positions[trade.symbol]?.quantity ?: BigDecimal.ZERO
                        val without = withoutEdits[trade.symbol]?.quantity ?: BigDecimal.ZERO
                        actual.compareTo(without) != 0
                    }
                }
                val (flow, known) = netContributions(trades, ::rateOn)
                contributions += flow
                contributionsComplete = contributionsComplete && known
                obscuredCash = obscuredCash || !known
            }
            var value: BigDecimal? = null
            var missingPrice = false
            var missingRate = false
            var held = false
            for ((symbol, position) in positions) {
                if (position.quantity.signum() <= 0) continue
                held = true
                val close = priceOn(byDate[symbol].orEmpty(), date)
                val provisionalAt = provisionalLastBars[symbol]
                val quote = quotes[symbol]?.takeIf {
                    it.hasPrice && it.currency.isNotBlank() && date == to &&
                        it.marketTime in 1L..now && utcDate(it.marketTime) == date &&
                        (close == null || utcDate(close.time) < date || it.updatesDailyBar(provisionalAt, now))
                }
                val raw = quote?.currency ?: rawCurrency(symbol)
                val currency = Currencies.unit(raw).major
                val splitBasis = splitBasisOn(splitsBySymbol[symbol].orEmpty(), date)
                val price = if (splitBasis == null) null else if (quote != null) {
                    BigDecimal.valueOf(quote.price) * factor(raw)
                } else close?.let {
                    BigDecimal.valueOf(it.price).multiply(splitBasis, MC) * factor(raw)
                }
                val fxRate = if (date == to && date == today) {
                    rate(liveFx, currency, homeMajor) ?: rateOn(currency, date)
                } else rateOn(currency, date)
                if (price == null) missingPrice = true
                if (fxRate == null) missingRate = true
                if (price != null && fxRate != null) {
                    value = (value ?: BigDecimal.ZERO).add(position.quantity.multiply(price).multiply(fxRate))
                }
            }
            // Never draw a fake dip: a total that omits an unpriced or unconvertible holding is
            // unknown for that day, so the chart breaks the line instead of showing a lower sum.
            if (!held) value = BigDecimal.ZERO
            else if (missingPrice || missingRate) value = null
            val complete = value != null && contributionsComplete
            if (!complete) partial = true
            points += PortfolioHistoryPoint(
                date, value, contributions, complete,
                if (obscuredCash) null else investmentCash(trades, ::rateOn),
            )
            date = date.plusDays(1)
        }
        return PortfolioHistory(
            downsample(points, maxPoints), partial, performance = PortfolioReturns.calculate(points),
        )
    }

    /**
     * Unrealized + realized + dividends minus standalone fees. Trade fees are already inside
     * the cost basis and realized gain, so they are never subtracted again. Null while a part
     * of the figure is unknown.
     */
    fun totalReturn(summary: PortfolioAnalyticsSummary): BigDecimal? {
        val unrealized = summary.unrealizedGain ?: return null
        if (!summary.complete) return unrealized
        return unrealized
            .add(summary.realizedGain ?: return null)
            .add(summary.dividends ?: return null)
            .subtract(summary.fees ?: return null)
    }

    /** Deterministic palette slots, collision-free for the keys on screen. */
    fun stableColorIndices(keys: List<String>): Map<String, Int> {
        val used = mutableSetOf<Int>()
        val result = LinkedHashMap<String, Int>()
        for (key in keys.sorted()) {
            var index = Math.floorMod(key.hashCode(), COLOR_COUNT)
            while (index in used && used.size < COLOR_COUNT) index = (index + 1) % COLOR_COUNT
            used += index
            result[key] = index
        }
        return result
    }

    /** Converts a ledger amount in [from] into [home], or null when the rate is unknown. */
    fun rate(fx: Map<String, Double>, from: String, to: String): BigDecimal? {
        if (from == to) return BigDecimal.ONE
        if (from.isBlank() || to.isBlank()) return null
        val rate = Portfolio.rate(fx, from, to) ?: return null
        if (!rate.isFinite() || rate <= 0.0) return null
        return BigDecimal.valueOf(rate)
    }

    private data class FlowTotals(
        val realized: BigDecimal,
        val dividends: BigDecimal,
        val standaloneFees: BigDecimal,
    )

    /** Converts a position's realized gain, dividends and standalone fees, or null if the rate is unknown. */
    private fun flowTotals(
        position: LedgerPosition,
        fx: Map<String, Double>,
        home: String,
        missingFx: MutableSet<String>,
    ): FlowTotals? {
        val needed = position.realizedGain.signum() != 0 || position.dividends.signum() != 0 ||
            position.standaloneFees.signum() != 0
        if (!needed) return FlowTotals(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)
        val currency = position.currency
        val rate = if (currency.isBlank()) null else rate(fx, currency, home)
        if (rate == null) {
            // A blank currency is unknown, not a 1:1 rate.
            missingFx += position.currency.ifBlank { "?" }
            return null
        }
        return FlowTotals(
            position.realizedGain.multiply(rate),
            position.dividends.multiply(rate),
            position.standaloneFees.multiply(rate),
        )
    }

    private fun netContributions(
        transactions: List<Transaction>,
        rateOn: (String, LocalDate) -> BigDecimal?,
    ): Pair<BigDecimal, Boolean> {
        var total = BigDecimal.ZERO
        var complete = true
        for (trade in transactions) {
            // A DRIP buy's cash came from a dividend, not a new contribution, so it must not
            // inflate net contributions even though its shares and cost basis still count.
            if (trade.source == TransactionSource.DRIP) continue
            val sign = when (trade.type) {
                TransactionType.BUY, TransactionType.OPENING_BALANCE -> BigDecimal.ONE
                TransactionType.SELL -> BigDecimal.ONE.negate()
                else -> continue
            }
            val quantity = trade.quantity ?: continue
            val price = trade.unitPrice ?: continue
            val amount = cashInHome(quantity * price * sign, trade, rateOn)
            if (amount == null) {
                complete = false
                continue
            }
            total += amount
        }
        return total to complete
    }

    private fun investmentCash(
        trades: List<Transaction>,
        rateOn: (String, LocalDate) -> BigDecimal?,
    ): BigDecimal? {
        var total = BigDecimal.ZERO
        val dividends = trades.filter { it.type == TransactionType.DIVIDEND }.associateBy { it.id }
        for (trade in trades) {
            val amount = when (trade.type) {
                TransactionType.DIVIDEND -> Drip.cash(trade)
                TransactionType.FEE -> (trade.fees.takeIf { it.signum() != 0 } ?: trade.unitPrice ?: continue).negate()
                TransactionType.BUY -> {
                    // Reinvested cash is already reflected in the market value of the new shares.
                    val reinvested = if (trade.source == TransactionSource.DRIP) {
                        (trade.quantity ?: return null) * (trade.unitPrice ?: return null)
                    } else BigDecimal.ZERO
                    (reinvested + trade.fees).negate()
                }
                TransactionType.SELL, TransactionType.OPENING_BALANCE -> trade.fees.negate()
                else -> continue
            }
            if (amount.signum() != 0) {
                val dividend = if (trade.source == TransactionSource.DRIP) dividends[trade.linkedId] else null
                val dividendRate = dividend?.takeIf {
                    Currencies.unit(it.currency).major == Currencies.unit(trade.currency).major
                }?.fxRate
                total += cashInHome(amount, trade, rateOn, dividendRate) ?: return null
            }
        }
        return total
    }

    private fun cashInHome(
        amount: BigDecimal,
        trade: Transaction,
        rateOn: (String, LocalDate) -> BigDecimal?,
        linkedFxRate: BigDecimal? = null,
    ): BigDecimal? {
        if (amount.signum() == 0) return BigDecimal.ZERO
        val currency = Currencies.unit(trade.currency).major
        if (currency.isBlank()) return null
        val fxRate = trade.fxRate?.takeIf { it.signum() > 0 }
            ?: linkedFxRate?.takeIf { it.signum() > 0 }
            ?: rateOn(currency, utcDate(trade.tradeTime)) ?: return null
        return amount * factor(trade.currency) * fxRate
    }

    // A blank migrated opening balance retained legacy quote units when no quote was cached.
    private fun Transaction.withMigratedQuoteUnit(rawCurrency: String): Transaction =
        if (source == TransactionSource.MIGRATED && type == TransactionType.OPENING_BALANCE &&
            currency.isBlank() && rawCurrency.isNotBlank()
        ) {
            copy(currency = rawCurrency)
        } else this

    private fun Quote.updatesDailyBar(provisionalAt: Long?, now: Long): Boolean {
        val session = regular
        if (provisionalAt == null) return session != null && now in session && marketTime in session
        if (marketTime < provisionalAt) return false
        return session == null || (marketTime >= session.start &&
            (now in session || maxOf(fetchedAt, marketTime) >= session.end))
    }

    private data class ShareChange(val trade: Transaction, val date: LocalDate, val quantity: BigDecimal)

    private data class HistorySplit(
        val date: LocalDate,
        val ratio: BigDecimal,
        val knownFrom: LocalDate?,
        val matched: Boolean,
        val adjustmentId: String? = null,
    )

    private fun reconcileSplits(events: List<SplitEvent>, trades: List<Transaction>): List<HistorySplit> {
        val splits = events.filter { it.numerator.signum() > 0 && it.denominator.signum() > 0 }
            .sortedBy { it.date }
        if (splits.isEmpty()) return emptyList()
        val changes = buildList {
            var position = LedgerPosition()
            for (trade in trades) {
                val updated = position.applyLedgerTrade(trade)
                if (updated.quantity.compareTo(position.quantity) != 0) {
                    add(ShareChange(trade, utcDate(trade.tradeTime), updated.quantity))
                }
                position = updated
            }
        }
        return splits.mapIndexed { index, split ->
            val ratio = split.numerator.divide(split.denominator, MC)
            val before = changes.lastOrNull { it.date < split.date }?.quantity ?: BigDecimal.ZERO
            if (before.signum() == 0) return@mapIndexed HistorySplit(split.date, ratio, split.date, matched = true)
            val nextSplit = splits.getOrNull(index + 1)?.date
            val candidates = changes.filter { it.date >= split.date && (nextSplit == null || it.date < nextSplit) }
            fun isRecordedSplit(change: ShareChange): Boolean =
                change.trade.type == TransactionType.SPLIT && change.trade.quantity?.let {
                    val recordedPrecision = it.stripTrailingZeros().scale().coerceAtLeast(1)
                    split.numerator.divide(split.denominator, recordedPrecision, RoundingMode.HALF_UP)
                        .compareTo(it) == 0
                } == true
            // A dated split row establishes the basis even alongside ordinary trades that day.
            // A delayed row can only do so if the share count has not changed in the meantime.
            val matching = candidates.firstOrNull { it.date == split.date && isRecordedSplit(it) }
                ?: candidates.firstOrNull()?.takeIf {
                    isRecordedSplit(it) || (it.trade.type == TransactionType.POSITION_ADJUSTMENT &&
                        (it.quantity * split.denominator).compareTo(before * split.numerator) == 0)
                }
            if (matching != null) {
                HistorySplit(
                    split.date, ratio, matching.date, matched = true,
                    adjustmentId = matching.trade.id.takeIf { matching.trade.type == TransactionType.POSITION_ADJUSTMENT },
                )
            } else {
                // A later absolute edit or a new position after exiting can anchor subsequent values.
                val reset = changes.firstOrNull {
                    it.date >= split.date &&
                        (it.trade.type == TransactionType.POSITION_ADJUSTMENT || it.quantity.signum() == 0)
                }
                HistorySplit(split.date, ratio, reset?.date, matched = false)
            }
        }
    }

    private fun splitBasisOn(splits: List<HistorySplit>, date: LocalDate): BigDecimal? {
        var factor = BigDecimal.ONE
        for (split in splits) {
            if (date < split.date) {
                // Yahoo closes use the latest share basis. Restore the basis for this date.
                factor = factor.multiply(split.ratio, MC)
            } else if (split.knownFrom == null || date < split.knownFrom) {
                return null
            }
        }
        return factor
    }

    private fun datedPrices(points: List<PricePoint>): List<Pair<LocalDate, PricePoint>> = points.asSequence()
        .filter { it.price.isFinite() && it.price > 0.0 }
        .sortedBy { it.time }
        .map { utcDate(it.time) to it }
        .toList()

    private fun priceOn(points: List<Pair<LocalDate, PricePoint>>, date: LocalDate): PricePoint? {
        var low = 0
        var high = points.size
        while (low < high) {
            val mid = (low + high) / 2
            if (points[mid].first <= date) low = mid + 1 else high = mid
        }
        return points.getOrNull(low - 1)?.second
    }

    private fun downsample(points: List<PortfolioHistoryPoint>, max: Int): List<PortfolioHistoryPoint> {
        if (points.size <= max || max < 3) return points
        val step = (points.size - 1).toDouble() / (max - 1)
        return List(max) { index ->
            points[(index * step).toInt().coerceAtMost(points.lastIndex)]
        }
    }

    private fun factor(currency: String): BigDecimal {
        val unit = Currencies.unit(currency)
        return if (unit.factor == 1.0) BigDecimal.ONE else BigDecimal.valueOf(unit.factor)
    }

    internal fun utcDate(time: Long): LocalDate = java.time.Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).toLocalDate()
}
