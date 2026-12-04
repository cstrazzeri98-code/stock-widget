package io.github.sebytzr16.stockwidget.ui.detail.cards

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.dividends.DividendGrowth
import io.github.sebytzr16.stockwidget.core.fundamentals.DividendFrequency
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsRules
import io.github.sebytzr16.stockwidget.core.fundamentals.compactCount
import io.github.sebytzr16.stockwidget.core.fundamentals.compactMoney
import io.github.sebytzr16.stockwidget.core.fundamentals.fractionPercent
import io.github.sebytzr16.stockwidget.core.fundamentals.growthPercent
import io.github.sebytzr16.stockwidget.core.fundamentals.majorCurrency
import io.github.sebytzr16.stockwidget.core.fundamentals.majorMoney
import io.github.sebytzr16.stockwidget.core.fundamentals.perShare
import io.github.sebytzr16.stockwidget.core.fundamentals.rangeText
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * The key statistics: size, trading activity and how volatile the price has been. Market values
 * are quoted in the major unit of the quote currency, prices in the quote currency itself.
 * The card itself lives in the detail screen, which merges these rows with the quote's own.
 */
internal fun statsMetrics(context: Context, stats: Fundamentals.Stats, currency: String): List<Metric> {
    val money = majorCurrency(currency)
    return buildList {
        stats.marketCap?.let { add(context.term(Term.MARKET_CAP, compactMoney(it, money))) }
        stats.enterpriseValue?.let { add(context.term(Term.ENTERPRISE_VALUE, compactMoney(it, money))) }
        stats.volume?.let { add(context.term(Term.VOLUME, compactCount(it))) }
        stats.averageVolume3m?.let { add(context.term(Term.AVG_VOLUME, compactCount(it))) }
        stats.sharesOutstanding?.let { add(context.term(Term.SHARES_OUT, compactCount(it))) }
        stats.floatShares?.let { add(context.term(Term.FLOAT, compactCount(it))) }
        stats.beta?.let { add(context.term(Term.BETA, Fmt.number(it, 2))) }
        stats.sharesShort?.let { add(context.term(Term.SHARES_SHORT, compactCount(it))) }
        stats.shortRatio?.let { add(context.term(Term.SHORT_RATIO, Fmt.number(it, 2))) }
        rangeText(stats.week52Low, stats.week52High, currency)?.let { add(context.term(Term.RANGE_52W, it)) }
    }
}

/** The company's business description and the facts around it. */
@Composable
internal fun CompanyCard(company: Fundamentals.Company) {
    val context = LocalContext.current
    val rows = buildList {
        company.sector?.let { add(context.term(Term.SECTOR, it)) }
        company.industry?.let { add(context.term(Term.INDUSTRY, it)) }
        company.website?.let { add(context.term(Term.WEBSITE, website(it))) }
        company.employees?.let { add(context.term(Term.EMPLOYEES, Fmt.number(it.toDouble(), 0))) }
    }
    if (rows.isEmpty() && company.description == null) return
    ExpandableCard(stringResource(R.string.fund_company)) {
        if (rows.isNotEmpty()) MetricList(rows)
        company.description?.let {
            GroupLabel(stringResource(R.string.fund_about))
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 12,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Reported results, valuation ratios and the yearly (or quarterly) revenue and income bars.
 * The statements are reported in their own currency, never in the quote's minor unit.
 */
@Composable
internal fun FinancialsCard(
    financials: Fundamentals.Financials,
    currency: String,
    statementsCurrency: String,
    zone: ZoneId,
    now: Long,
) {
    val context = LocalContext.current
    val rows = buildList {
        financials.revenue?.let { add(context.term(Term.REVENUE, compactMoney(it, statementsCurrency))) }
        financials.earnings?.let { add(context.term(Term.NET_INCOME, compactMoney(it, statementsCurrency))) }
        financials.grossProfit?.let { add(context.term(Term.GROSS_PROFIT, compactMoney(it, statementsCurrency))) }
        financials.ebitda?.let { add(context.term(Term.EBITDA, compactMoney(it, statementsCurrency))) }
        financials.epsTrailing?.let { add(context.term(Term.EPS_TTM, perShare(it, majorCurrency(currency)))) }
        financials.epsForward?.let { add(context.term(Term.EPS_FORWARD, perShare(it, majorCurrency(currency)))) }
        financials.peTrailing?.let { add(context.term(Term.PE_TTM, Fmt.number(it, 2))) }
        financials.peForward?.let { add(context.term(Term.PE_FORWARD, Fmt.number(it, 2))) }
        financials.grossMargin?.let { add(context.term(Term.GROSS_MARGIN, fractionPercent(it))) }
        financials.operatingMargin?.let { add(context.term(Term.OPERATING_MARGIN, fractionPercent(it))) }
        financials.netMargin?.let { add(context.term(Term.NET_MARGIN, fractionPercent(it))) }
        financials.totalCash?.let { add(context.term(Term.CASH, compactMoney(it, statementsCurrency))) }
        financials.totalDebt?.let { add(context.term(Term.DEBT, compactMoney(it, statementsCurrency))) }
        financials.freeCashFlow?.let { add(context.term(Term.FCF, compactMoney(it, statementsCurrency))) }
        // Growth keeps its sign: a shrinking figure reads "−3.50%", never "3.50%".
        financials.revenueGrowth?.let { add(context.term(Term.REVENUE_GROWTH, growthPercent(it), it >= 0.0)) }
        financials.earningsGrowth?.let { add(context.term(Term.EARNINGS_GROWTH, growthPercent(it), it >= 0.0)) }
        // A cached snapshot can outlive its date; only a report still ahead of us is shown.
        financials.nextEarningsDate?.takeIf { it > now }
            ?.let { add(context.term(Term.NEXT_EARNINGS, reportedDateText(context, it, zone))) }
    }
    val periods = if (financials.annual.size >= 2) financials.annual else financials.quarterly
    val caption = if (financials.annual.size >= 2) R.string.fund_chart_annual else R.string.fund_chart_quarterly
    if (rows.isEmpty() && periods.size < 2) return
    ExpandableCard(stringResource(R.string.fund_financials)) {
        if (rows.isNotEmpty()) MetricList(rows)
        if (periods.size >= 2) PeriodChart(periods, stringResource(caption), statementsCurrency)
    }
}

/** Dividends, their inferred cadence and the income the user's own shares would pay. */
@Composable
internal fun DividendsCard(dividends: Fundamentals.Dividends, currency: String, shares: Double?, zone: ZoneId) {
    val context = LocalContext.current
    val rows = buildList {
        dividends.yield?.let { add(context.term(Term.DIVIDEND_YIELD, fractionPercent(it))) }
        dividends.rate?.let { add(context.term(Term.DIVIDEND_RATE, perShare(it, currency))) }
        frequencyLabel(dividends.frequency)?.let {
            add(context.term(Term.DIVIDEND_FREQUENCY, context.getString(it)))
        }
        dividends.lastPayment?.let { add(context.term(Term.LAST_PAYMENT, perShare(it, currency))) }
        dividends.exDate?.let { add(context.term(Term.EX_DATE, reportedDateText(context, it, zone))) }
        dividends.payDate?.let { add(context.term(Term.PAY_DATE, reportedDateText(context, it, zone))) }
        dividends.payoutRatio?.let { add(context.term(Term.PAYOUT, fractionPercent(it))) }
        FundamentalsRules.estimatedAnnualIncome(dividends.rate, shares)?.let {
            add(context.term(Term.ESTIMATED_INCOME, majorMoney(it, currency)))
        }
    }
    if (rows.isEmpty()) return
    ExpandableCard(stringResource(R.string.fund_dividends)) {
        MetricList(rows)
        if (shares != null && shares > 0.0) Note(stringResource(R.string.fund_estimate_note))
    }
}

/**
 * Dividend growth from the cash-dividend history we already fetch: five-year CAGR, the streak of
 * yearly increases and the number of cuts in the last ten years. Hidden until at least two years
 * of payments exist, because a single year says nothing about growth.
 */
@Composable
internal fun DividendGrowthCard(growth: DividendGrowth) {
    val context = LocalContext.current
    val rows = buildList {
        growth.cagrPercent?.let { add(context.term(Term.DIVIDEND_CAGR, Fmt.percent(it))) }
        add(context.term(Term.DIVIDEND_STREAK, growth.streakYears.toString()))
        add(context.term(Term.DIVIDEND_CUTS, growth.cuts10y.toString()))
    }
    ExpandableCard(
        stringResource(R.string.fund_dividend_growth),
        subtitle = stringResource(R.string.fund_dividend_growth_years, growth.firstYear, growth.lastYear),
    ) { MetricList(rows) }
}

/** Analyst consensus and price targets, always labelled as opinions rather than advice. */
@Composable
internal fun AnalystsCard(analysts: Fundamentals.Analysts, currency: String) {
    val context = LocalContext.current
    val rows = buildList {
        analysts.recommendationKey?.let { key ->
            recommendationLabel(key)?.let { add(context.term(Term.REC_KEY, context.getString(it))) }
        }
        analysts.recommendationMean?.let { add(context.term(Term.REC_MEAN, Fmt.number(it, 2))) }
        analysts.count?.let { add(context.term(Term.ANALYST_COUNT, Fmt.number(it.toDouble(), 0))) }
        analysts.targetLow?.let { add(context.term(Term.TARGET_LOW, perShare(it, currency))) }
        analysts.targetMean?.let { add(context.term(Term.TARGET_MEAN, perShare(it, currency))) }
        analysts.targetHigh?.let { add(context.term(Term.TARGET_HIGH, perShare(it, currency))) }
        // Zero is a real answer here ("no analyst says sell"), so it is shown, never dropped.
        listOf(
            R.string.fund_rec_strong_buy to analysts.strongBuy,
            R.string.fund_rec_buy to analysts.buy,
            R.string.fund_rec_hold to analysts.hold,
            R.string.fund_rec_sell to analysts.sell,
            R.string.fund_rec_strong_sell to analysts.strongSell,
        ).forEach { (label, count) ->
            count?.let { add(Metric(context.getString(label), Fmt.number(it.toDouble(), 0), R.string.fund_ex_recommendation)) }
        }
    }
    if (rows.isEmpty()) return
    ExpandableCard(stringResource(R.string.fund_analysts), subtitle = stringResource(R.string.fund_analyst_note)) {
        MetricList(rows)
    }
}

/**
 * Next earnings date and EPS estimate, then the last four reported quarters with actual vs
 * estimate EPS and the surprise. Per-share amounts use the quote's major currency. The card
 * hides itself when Yahoo published neither a date nor a history, so ETFs and crypto stay clean.
 */
@Composable
internal fun EarningsCard(earnings: Fundamentals.Earnings, currency: String, zone: ZoneId, now: Long) {
    val context = LocalContext.current
    val money = majorCurrency(currency)
    val rows = buildList {
        // A cached snapshot can outlive its date; only a report still ahead of us is shown.
        earnings.nextDate?.takeIf { it > now }?.let {
            add(
                context.term(
                    if (earnings.nextDateEstimate) Term.NEXT_REPORT_ESTIMATE else Term.NEXT_REPORT,
                    reportedDateText(context, it, zone),
                ),
            )
        }
        earnings.nextEpsEstimate?.let { add(context.term(Term.EPS_ESTIMATE, perShare(it, money))) }
    }
    val history = earnings.history.takeLast(4)
    if (rows.isEmpty() && history.isEmpty()) return
    ExpandableCard(stringResource(R.string.fund_earnings_section), subtitle = stringResource(R.string.fund_earnings_subtitle)) {
        if (rows.isNotEmpty()) MetricList(rows)
        if (history.isNotEmpty()) {
            GroupLabel(stringResource(R.string.fund_eps_history))
            EarningsHistoryHeader(money)
            history.asReversed().forEach { quarter -> EarningsHistoryRow(quarter, money) }
            Note(stringResource(R.string.fund_earnings_note))
        }
    }
}

@Composable
private fun EarningsHistoryHeader(currency: String) {
    val text3 = LocalPalette.current.text3
    // The first column holds the quarter labels below it, so it gets no header; the currency
    // belongs to the Actual/Estimate columns, which is where it is shown.
    val withCurrency = { label: String -> if (currency.isBlank()) label else "$label · $currency" }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp)) {
        Text("", style = MaterialTheme.typography.labelSmall, color = text3, modifier = Modifier.weight(1.4f))
        Text(withCurrency(stringResource(R.string.fund_eps_actual)), style = MaterialTheme.typography.labelSmall, color = text3, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(withCurrency(stringResource(R.string.fund_eps_estimate_short)), style = MaterialTheme.typography.labelSmall, color = text3, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.fund_eps_surprise), style = MaterialTheme.typography.labelSmall, color = text3, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun EarningsHistoryRow(quarter: Fundamentals.Quarter, currency: String) {
    // A history row can state its own currency (a cross-listed issuer reports in another one);
    // fall back to the quote's major unit when it carries none.
    val rowCurrency = quarter.currency.takeIf { it.isNotBlank() }?.let { majorCurrency(it) } ?: currency
    RowDivider()
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(quarter.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.4f))
        Text(
            quarter.actualEps?.let { perShare(it, rowCurrency) } ?: Fmt.UNAVAILABLE,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        Text(
            quarter.estimateEps?.let { perShare(it, rowCurrency) } ?: Fmt.UNAVAILABLE,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        val surprise = quarter.surprisePercent
        Text(
            surprise?.let { Fmt.percent(it, signed = true) } ?: Fmt.UNAVAILABLE,
            style = MaterialTheme.typography.bodyMedium,
            color = surprise?.let { trendColor(it >= 0.0) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Ownership split plus the recent insider filings, with their dates and source. */
@Composable
internal fun OwnershipCard(
    ownership: Fundamentals.Ownership?,
    transactions: List<Fundamentals.InsiderTransaction>,
    currency: String,
) {
    val context = LocalContext.current
    val rows = buildList {
        ownership?.insiders?.let { add(context.term(Term.INSIDERS, fractionPercent(it))) }
        ownership?.institutions?.let { add(context.term(Term.INSTITUTIONS, fractionPercent(it))) }
    }
    if (rows.isEmpty() && transactions.isEmpty()) return
    ExpandableCard(stringResource(R.string.fund_ownership)) {
        if (rows.isNotEmpty()) MetricList(rows)
        if (transactions.isNotEmpty()) {
            GroupLabel(stringResource(R.string.fund_insider_recent))
            transactions.take(6).forEach { InsiderRow(it, currency) }
            Note(stringResource(R.string.fund_source, Fundamentals.InsiderTransaction.SOURCE))
        }
    }
}

@Composable
private fun InsiderRow(transaction: Fundamentals.InsiderTransaction, currency: String) {
    val context = LocalContext.current
    val text3 = LocalPalette.current.text3
    RowDivider()
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(transaction.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        val detail = listOfNotNull(
            transaction.relation,
            transaction.date?.let { dateText(context, it) },
            transaction.shares?.let { context.getString(R.string.fund_insider_shares, Fmt.compact(it)) },
            transaction.value?.let { compactMoney(it, majorCurrency(currency)) },
        ).joinToString(" · ")
        if (detail.isNotBlank()) {
            Text(detail, style = MaterialTheme.typography.labelSmall, color = text3, modifier = Modifier.padding(top = 2.dp))
        }
        transaction.text?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Fund facts: cost, size, yield, and the largest positions and sectors. */
@Composable
internal fun EtfCard(etf: Fundamentals.Etf, statementsCurrency: String) {
    val context = LocalContext.current
    val rows = buildList {
        etf.expenseRatio?.let { add(context.term(Term.EXPENSE_RATIO, fractionPercent(it))) }
        etf.totalAssets?.let { add(context.term(Term.TOTAL_ASSETS, compactMoney(it, statementsCurrency))) }
        etf.yield?.let { add(context.term(Term.ETF_YIELD, fractionPercent(it))) }
    }
    val holdings = etf.topHoldings.take(8).map { holding ->
        Metric(
            holding.name?.let { "${holding.symbol} · $it" } ?: holding.symbol,
            fractionPercent(holding.weight),
            R.string.fund_ex_holdings,
        )
    }
    val sectors = etf.sectorWeights.take(6).map { sector ->
        Metric(sectorName(sector.sector), fractionPercent(sector.weight), R.string.fund_ex_sectors)
    }
    if (rows.isEmpty() && holdings.isEmpty() && sectors.isEmpty()) return
    ExpandableCard(stringResource(R.string.fund_etf)) {
        if (rows.isNotEmpty()) MetricList(rows)
        if (holdings.isNotEmpty()) {
            GroupLabel(stringResource(R.string.fund_top_holdings))
            MetricList(holdings)
        }
        if (sectors.isNotEmpty()) {
            GroupLabel(stringResource(R.string.fund_sector_weights))
            MetricList(sectors)
        }
    }
}

/**
 * What an index publishes; constituents are not part of this source, so none are invented.
 * The 52-week range belongs to the key statistics card, so it is not repeated here.
 */
@Composable
internal fun IndexCard(stats: Fundamentals.Stats?) {
    val context = LocalContext.current
    val rows = stats?.let {
        buildList {
            it.volume?.let { value -> add(context.term(Term.VOLUME, compactCount(value))) }
            it.averageVolume3m?.let { value -> add(context.term(Term.AVG_VOLUME, compactCount(value))) }
        }
    }.orEmpty()
    ExpandableCard(stringResource(R.string.fund_index), initiallyExpanded = rows.isNotEmpty()) {
        if (rows.isNotEmpty()) MetricList(rows)
        Note(stringResource(R.string.fund_index_note))
    }
}

/** Crypto supply, market value and 24-hour volume, quoted in the trading currency. */
@Composable
internal fun CryptoCard(crypto: Fundamentals.Crypto, currency: String) {
    val context = LocalContext.current
    val money = majorCurrency(currency)
    val rows = buildList {
        crypto.circulatingSupply?.let { add(context.term(Term.CIRCULATING_SUPPLY, compactCount(it.toLong()))) }
        crypto.marketCap?.let { add(context.term(Term.MARKET_CAP, compactMoney(it, money))) }
        crypto.volume24h?.let { add(context.term(Term.CRYPTO_VOLUME, compactMoney(it, money))) }
    }
    if (rows.isEmpty()) return
    ExpandableCard(stringResource(R.string.fund_crypto), initiallyExpanded = true) { MetricList(rows) }
}

/**
 * Revenue and net income per period, drawn with Canvas: one pair of bars per period, revenue in
 * the theme's accent and income in green or red. Labels sit under their own bars, so a value
 * never needs to be guessed from a legend colour alone.
 */
@Composable
private fun PeriodChart(periods: List<Fundamentals.Period>, caption: String, currency: String) {
    val context = LocalContext.current
    val shown = periods.takeLast(4)
    val values = shown.flatMap { listOfNotNull(it.revenue, it.earnings) }
    if (values.isEmpty()) return
    val revenueColor = MaterialTheme.colorScheme.primary
    val incomeUp = LocalPalette.current.upLine
    val incomeDown = LocalPalette.current.downLine
    val baseline = LocalPalette.current.text3
    // TalkBack gets the figures themselves; the bars are the visual summary of the rows above.
    val description = caption + ": " + shown.joinToString("; ") { period ->
        listOfNotNull(
            period.label.takeIf { it.isNotBlank() },
            period.revenue?.let { context.getString(R.string.fund_revenue) + " " + compactMoney(it, currency) },
            period.earnings?.let { context.getString(R.string.fund_earnings) + " " + compactMoney(it, currency) },
        ).joinToString(", ")
    }
    Text(caption, style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3, modifier = Modifier.padding(top = 14.dp))
    val income = shown.mapNotNull { it.earnings }
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LegendDot(revenueColor, stringResource(R.string.fund_revenue))
        // Income bars are green for a profit and red for a loss, so the legend must match them.
        when {
            income.any { it < 0.0 } && income.any { it >= 0.0 } -> {
                LegendDot(incomeUp, stringResource(R.string.fund_earnings_gain))
                LegendDot(incomeDown, stringResource(R.string.fund_earnings_loss))
            }
            income.isNotEmpty() && income.all { it < 0.0 } -> LegendDot(incomeDown, stringResource(R.string.fund_earnings))
            else -> LegendDot(incomeUp, stringResource(R.string.fund_earnings))
        }
    }
    Canvas(
        Modifier.fillMaxWidth().padding(top = 8.dp).height(120.dp)
            .semantics { contentDescription = description },
    ) {
        val maxValue = maxOf(values.maxOrNull() ?: 0.0, 0.0)
        val minValue = minOf(values.minOrNull() ?: 0.0, 0.0)
        val span = (maxValue - minValue).takeIf { it > 0.0 } ?: 1.0
        val pad = 4.dp.toPx()
        val usable = size.height - 2 * pad
        fun y(value: Double): Float = (pad + (usable * (maxValue - value) / span)).toFloat()
        val zeroY = y(0.0)
        val slot = size.width / shown.size
        val barWidth = minOf(slot * 0.2f, 22.dp.toPx())
        val gap = 2.dp.toPx()
        if (minValue < 0.0) {
            drawLine(baseline.copy(alpha = 0.5f), Offset(0f, zeroY), Offset(size.width, zeroY), 1.dp.toPx())
        }
        shown.forEachIndexed { index, period ->
            val center = slot * index + slot / 2
            period.revenue?.let { drawBar(revenueColor, center - barWidth - gap, y(it), zeroY, barWidth) }
            period.earnings?.let { drawBar(if (it >= 0.0) incomeUp else incomeDown, center + gap, y(it), zeroY, barWidth) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        shown.forEach { period ->
            Text(
                period.label.ifBlank { Fmt.UNAVAILABLE },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = LocalPalette.current.text3,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun DrawScope.drawBar(color: Color, x: Float, top: Float, zeroY: Float, width: Float) {
    val height = maxOf(abs(zeroY - top), 1.5.dp.toPx())
    drawRoundRect(
        color = color,
        topLeft = Offset(x, min(zeroY, top)),
        size = Size(width, height),
        cornerRadius = CornerRadius(3.dp.toPx()),
    )
}

private fun website(url: String): String =
    url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

private fun sectorName(raw: String): String =
    raw.replace('_', ' ').split(' ').joinToString(" ") { word ->
        word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

private fun frequencyLabel(frequency: DividendFrequency): Int? = when (frequency) {
    DividendFrequency.ANNUAL -> R.string.fund_freq_annual
    DividendFrequency.SEMIANNUAL -> R.string.fund_freq_semiannual
    DividendFrequency.QUARTERLY -> R.string.fund_freq_quarterly
    DividendFrequency.MONTHLY -> R.string.fund_freq_monthly
    DividendFrequency.UNKNOWN -> null
}

private fun recommendationLabel(key: String): Int? = when (key.lowercase(Locale.ROOT).replace("_", "")) {
    "strongbuy" -> R.string.fund_rec_strong_buy
    "buy", "outperform" -> R.string.fund_rec_buy
    "hold", "neutral" -> R.string.fund_rec_hold
    "underperform", "sell" -> R.string.fund_rec_sell
    "strongsell" -> R.string.fund_rec_strong_sell
    else -> null
}
