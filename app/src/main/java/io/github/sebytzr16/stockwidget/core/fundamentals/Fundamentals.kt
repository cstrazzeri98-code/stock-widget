package io.github.sebytzr16.stockwidget.core.fundamentals

import io.github.sebytzr16.stockwidget.core.Currencies
import kotlin.math.roundToInt

/** Yahoo instrument families; the detail cards adapt to them. */
enum class InstrumentKind { EQUITY, ETF, INDEX, CRYPTO, CURRENCY, FUTURE, OTHER }

/** The expandable detail cards. A card still hides when its section is missing. */
enum class FundamentalsCard { KEY_STATS, COMPANY, FINANCIALS, DIVIDENDS, ANALYSTS, EARNINGS, OWNERSHIP, ETF, INDEX, CRYPTO }

/** Dividend cadence, inferred from the annual rate and the last cash payment. */
enum class DividendFrequency { ANNUAL, SEMIANNUAL, QUARTERLY, MONTHLY, UNKNOWN }

/**
 * Type-specific fundamentals for one symbol, from Yahoo's v10 quoteSummary (cookie + crumb).
 * Every field is nullable: a value the source omits stays null and is rendered as "—", never
 * as zero. Prices are in [currency], statements in [statementCurrency]; ratios and margins are
 * fractions (0.0052 is 0.52%).
 */
data class Fundamentals(
    val symbol: String,
    val fetchedAt: Long,
    val currency: String = "",
    /**
     * The currency the financial statements are reported in. Yahoo may quote the price in a
     * minor unit (GBp, ZAc, ILA) while the statements stay in the major one (GBP, ZAR, ILS).
     */
    val financialCurrency: String = "",
    /** Yahoo's quote type (EQUITY, ETF, CRYPTOCURRENCY, …); see [FundamentalsRules.instrument]. */
    val type: String = "",
    val stats: Stats? = null,
    val company: Company? = null,
    val financials: Financials? = null,
    val dividends: Dividends? = null,
    val analysts: Analysts? = null,
    val ownership: Ownership? = null,
    val insiderTransactions: List<InsiderTransaction> = emptyList(),
    val etf: Etf? = null,
    val crypto: Crypto? = null,
    /** Earnings estimates and the recent surprise history; null for ETFs, indices and crypto. */
    val earnings: Earnings? = null,
) {
    data class Stats(
        val marketCap: Double? = null,
        val enterpriseValue: Double? = null,
        val volume: Long? = null,
        val averageVolume3m: Long? = null,
        val sharesOutstanding: Long? = null,
        val floatShares: Long? = null,
        val beta: Double? = null,
        val sharesShort: Long? = null,
        val shortRatio: Double? = null,
        val week52High: Double? = null,
        val week52Low: Double? = null,
    )

    data class Company(
        val description: String? = null,
        val sector: String? = null,
        val industry: String? = null,
        val website: String? = null,
        val employees: Long? = null,
        val country: String? = null,
    )

    data class Financials(
        val revenue: Double? = null,
        val earnings: Double? = null,
        val grossProfit: Double? = null,
        val ebitda: Double? = null,
        val epsTrailing: Double? = null,
        val epsForward: Double? = null,
        val peTrailing: Double? = null,
        val peForward: Double? = null,
        /** Fractions of revenue. */
        val grossMargin: Double? = null,
        val operatingMargin: Double? = null,
        val netMargin: Double? = null,
        val totalCash: Double? = null,
        val totalDebt: Double? = null,
        val freeCashFlow: Double? = null,
        /** Fractions: 0.08 is 8%. */
        val revenueGrowth: Double? = null,
        val earningsGrowth: Double? = null,
        /** Epoch millis of the next scheduled report, when Yahoo knows it. */
        val nextEarningsDate: Long? = null,
        val quarterly: List<Period> = emptyList(),
        val annual: List<Period> = emptyList(),
    )

    /** One reported period: a label ("2023", "1Q2024") and its figures in [statementCurrency]. */
    data class Period(val label: String, val revenue: Double? = null, val earnings: Double? = null)

    data class Dividends(
        /** Fraction of price: 0.0052 is 0.52%. */
        val yield: Double? = null,
        /** Money per share per year. */
        val rate: Double? = null,
        val frequency: DividendFrequency = DividendFrequency.UNKNOWN,
        val lastPayment: Double? = null,
        val exDate: Long? = null,
        val payDate: Long? = null,
        /** Fraction of earnings paid out: 0.15 is 15%. */
        val payoutRatio: Double? = null,
    )

    data class Analysts(
        /** 1 is a strong buy, 5 a strong sell. */
        val recommendationMean: Double? = null,
        val recommendationKey: String? = null,
        val count: Int? = null,
        val targetLow: Double? = null,
        val targetMean: Double? = null,
        val targetHigh: Double? = null,
        val strongBuy: Int? = null,
        val buy: Int? = null,
        val hold: Int? = null,
        val sell: Int? = null,
        val strongSell: Int? = null,
    )

    data class Ownership(
        /** Fractions of shares outstanding. */
        val insiders: Double? = null,
        val institutions: Double? = null,
    )

    data class InsiderTransaction(
        val name: String,
        val relation: String? = null,
        /** Epoch millis of the transaction. */
        val date: Long? = null,
        val shares: Long? = null,
        val value: Double? = null,
        val text: String? = null,
        /** Provenance shown with the filing date; Yahoo relays these from SEC Form 4. */
        val source: String = SOURCE,
    ) {
        companion object {
            const val SOURCE = "Yahoo/SEC Form 4"
        }
    }

    data class Etf(
        /** Fraction of assets: 0.0009 is 0.09%. */
        val expenseRatio: Double? = null,
        val totalAssets: Double? = null,
        /** Fraction of price: 0.0129 is 1.29%. */
        val yield: Double? = null,
        val topHoldings: List<HoldingWeight> = emptyList(),
        val sectorWeights: List<SectorWeight> = emptyList(),
        /** Fraction invested in stocks, when the provider includes the asset breakdown. */
        val stockWeight: Double? = null,
    )

    data class HoldingWeight(val symbol: String, val name: String? = null, val weight: Double? = null)

    data class SectorWeight(val sector: String, val weight: Double? = null)

    data class Crypto(
        val circulatingSupply: Double? = null,
        val marketCap: Double? = null,
        val volume24h: Double? = null,
    )

    /**
     * The next scheduled report and the last four reported quarters. EPS figures are per share
     * in [Fundamentals.currency]; a quarter only stores what the source published, so a missing
     * estimate or surprise stays null rather than becoming zero.
     */
    data class Earnings(
        /** Epoch millis of the next scheduled report, when Yahoo knows it. */
        val nextDate: Long? = null,
        /** True when [nextDate] is an estimate rather than a confirmed date. */
        val nextDateEstimate: Boolean = false,
        /** Consensus EPS for the upcoming quarter. */
        val nextEpsEstimate: Double? = null,
        /** The most recent quarters, oldest first, as Yahoo returns them. */
        val history: List<Quarter> = emptyList(),
    )

    /** One reported quarter: its label ("4Q2025"), actual and estimated EPS, and the surprise. */
    data class Quarter(
        val label: String,
        val actualEps: Double? = null,
        val estimateEps: Double? = null,
        /** The surprise as a percentage: 6.34 is a 6.34% beat. */
        val surprisePercent: Double? = null,
        /**
         * The currency these EPS figures are quoted in, when the source reports one (a
         * cross-listed instrument can report results in a different currency from its quote).
         * Empty means the quote's major currency applies.
         */
        val currency: String = "",
    )
}

/** Pure rules shared by the repository, the cards and the tests. */
object FundamentalsRules {

    /** How long a fetched snapshot stays fresh; older snapshots still show, marked stale. */
    const val CACHE_TTL_MS = 24 * 3_600_000L

    fun instrument(symbol: String, type: String): InstrumentKind = when {
        type.equals("CRYPTOCURRENCY", ignoreCase = true) -> InstrumentKind.CRYPTO
        type.equals("ETF", ignoreCase = true) || type.equals("MUTUALFUND", ignoreCase = true) -> InstrumentKind.ETF
        type.equals("INDEX", ignoreCase = true) || symbol.startsWith("^") -> InstrumentKind.INDEX
        type.equals("CURRENCY", ignoreCase = true) || symbol.endsWith("=X") -> InstrumentKind.CURRENCY
        type.equals("FUTURE", ignoreCase = true) -> InstrumentKind.FUTURE
        type.equals("EQUITY", ignoreCase = true) -> InstrumentKind.EQUITY
        else -> InstrumentKind.OTHER
    }

    /** The cards that can apply to an instrument; each still hides when its section is missing. */
    fun cards(kind: InstrumentKind): List<FundamentalsCard> = when (kind) {
        InstrumentKind.EQUITY -> listOf(
            FundamentalsCard.KEY_STATS,
            FundamentalsCard.COMPANY,
            FundamentalsCard.FINANCIALS,
            FundamentalsCard.DIVIDENDS,
            FundamentalsCard.ANALYSTS,
            FundamentalsCard.EARNINGS,
            FundamentalsCard.OWNERSHIP,
        )
        InstrumentKind.ETF -> listOf(FundamentalsCard.KEY_STATS, FundamentalsCard.ETF, FundamentalsCard.DIVIDENDS)
        InstrumentKind.INDEX -> listOf(FundamentalsCard.KEY_STATS, FundamentalsCard.INDEX)
        InstrumentKind.CRYPTO -> listOf(FundamentalsCard.KEY_STATS, FundamentalsCard.CRYPTO)
        InstrumentKind.CURRENCY, InstrumentKind.FUTURE, InstrumentKind.OTHER -> listOf(FundamentalsCard.KEY_STATS)
    }

    fun isStale(fundamentals: Fundamentals, now: Long): Boolean =
        fundamentals.fetchedAt <= 0L || now - fundamentals.fetchedAt > CACHE_TTL_MS

    /** Drops the snapshots past [CACHE_TTL_MS], so the persisted cache cannot grow forever. */
    fun prune(values: Map<String, Fundamentals>, now: Long): Map<String, Fundamentals> =
        values.filterValues { !isStale(it, now) }

    /** Dividend cadence from the annual rate and the last cash payment; unknown when either is missing. */
    fun frequency(annualRate: Double?, lastPayment: Double?): DividendFrequency {
        if (annualRate == null || lastPayment == null) return DividendFrequency.UNKNOWN
        if (!annualRate.isFinite() || !lastPayment.isFinite()) return DividendFrequency.UNKNOWN
        if (annualRate <= 0.0 || lastPayment <= 0.0) return DividendFrequency.UNKNOWN
        return when ((annualRate / lastPayment).roundToInt()) {
            1 -> DividendFrequency.ANNUAL
            2 -> DividendFrequency.SEMIANNUAL
            4 -> DividendFrequency.QUARTERLY
            12 -> DividendFrequency.MONTHLY
            else -> DividendFrequency.UNKNOWN
        }
    }

    /** A yearly dividend estimate for the shares the user owns; null when either side is missing. */
    fun estimatedAnnualIncome(annualRate: Double?, shares: Double?): Double? {
        val rate = annualRate?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val owned = shares?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return rate * owned
    }
}

/**
 * The currency the statements are reported in: Yahoo's [Fundamentals.financialCurrency] when it
 * knows it, otherwise the quote currency with its minor unit resolved (GBp → GBP). Statements
 * are always reported in a major unit, so applying a minor-unit factor to them would be wrong.
 * Market caps, earnings per share and analyst targets are quoted in the major unit of
 * [Fundamentals.currency] instead: a foreign issuer can report in CNY while trading in USD.
 */
val Fundamentals.statementCurrency: String
    get() = Currencies.unit(financialCurrency.ifBlank { currency }).major
