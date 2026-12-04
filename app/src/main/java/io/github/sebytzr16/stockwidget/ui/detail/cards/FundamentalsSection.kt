package io.github.sebytzr16.stockwidget.ui.detail.cards

import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsCard
import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsRules
import io.github.sebytzr16.stockwidget.core.exchangeZone
import io.github.sebytzr16.stockwidget.core.fundamentals.statementCurrency
import io.github.sebytzr16.stockwidget.ui.DetailUi
import io.github.sebytzr16.stockwidget.ui.FundamentalsLoad
import io.github.sebytzr16.stockwidget.ui.Ui
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import java.time.ZoneId
import kotlinx.coroutines.delay

/** One label/value pair; [explanation] makes the label tappable for a short glossary dialog. */
internal data class Metric(
    val label: String,
    val value: String,
    @StringRes val explanation: Int? = null,
    /** Colors the value green (gain) or red (loss) when set. */
    val signal: Boolean? = null,
)

/** Every metric the cards can show, with its explanation string in one place. */
internal enum class Term(@StringRes val title: Int, @StringRes val explanation: Int) {
    MARKET_CAP(R.string.fund_market_cap, R.string.fund_ex_market_cap),
    ENTERPRISE_VALUE(R.string.fund_enterprise_value, R.string.fund_ex_enterprise_value),
    VOLUME(R.string.volume, R.string.fund_ex_volume),
    AVG_VOLUME(R.string.fund_volume_avg, R.string.fund_ex_volume),
    SHARES_OUT(R.string.fund_shares_outstanding, R.string.fund_ex_shares),
    FLOAT(R.string.fund_float, R.string.fund_ex_shares),
    BETA(R.string.fund_beta, R.string.fund_ex_beta),
    SHARES_SHORT(R.string.fund_short_interest, R.string.fund_ex_short_interest),
    SHORT_RATIO(R.string.fund_short_ratio, R.string.fund_ex_short_interest),
    RANGE_52W(R.string.fund_range_52w, R.string.fund_ex_range_52w),
    SECTOR(R.string.fund_sector, R.string.fund_ex_company),
    INDUSTRY(R.string.fund_industry, R.string.fund_ex_company),
    WEBSITE(R.string.fund_website, R.string.fund_ex_company),
    EMPLOYEES(R.string.fund_employees, R.string.fund_ex_company),
    REVENUE(R.string.fund_revenue, R.string.fund_ex_revenue_earnings),
    NET_INCOME(R.string.fund_earnings, R.string.fund_ex_revenue_earnings),
    GROSS_PROFIT(R.string.fund_gross_profit, R.string.fund_ex_revenue_earnings),
    EBITDA(R.string.fund_ebitda, R.string.fund_ex_revenue_earnings),
    EPS_TTM(R.string.fund_eps_ttm, R.string.fund_ex_eps),
    EPS_FORWARD(R.string.fund_eps_forward, R.string.fund_ex_eps),
    PE_TTM(R.string.fund_pe_ttm, R.string.fund_ex_pe),
    PE_FORWARD(R.string.fund_pe_forward, R.string.fund_ex_pe),
    GROSS_MARGIN(R.string.fund_gross_margin, R.string.fund_ex_margins),
    OPERATING_MARGIN(R.string.fund_operating_margin, R.string.fund_ex_margins),
    NET_MARGIN(R.string.fund_net_margin, R.string.fund_ex_margins),
    CASH(R.string.fund_cash, R.string.fund_ex_cash_debt),
    DEBT(R.string.fund_debt, R.string.fund_ex_cash_debt),
    FCF(R.string.fund_fcf, R.string.fund_ex_fcf),
    REVENUE_GROWTH(R.string.fund_revenue_growth, R.string.fund_ex_growth),
    EARNINGS_GROWTH(R.string.fund_earnings_growth, R.string.fund_ex_growth),
    NEXT_EARNINGS(R.string.fund_next_earnings, R.string.fund_ex_next_earnings),
    NEXT_REPORT(R.string.fund_next_report, R.string.fund_ex_next_earnings),
    NEXT_REPORT_ESTIMATE(R.string.fund_next_report_estimated, R.string.fund_ex_next_earnings),
    EPS_ESTIMATE(R.string.fund_eps_estimate, R.string.fund_ex_eps),
    DIVIDEND_YIELD(R.string.fund_dividend_yield, R.string.fund_ex_dividend),
    DIVIDEND_RATE(R.string.fund_dividend_rate, R.string.fund_ex_dividend),
    DIVIDEND_FREQUENCY(R.string.fund_dividend_frequency, R.string.fund_ex_frequency),
    LAST_PAYMENT(R.string.fund_last_payment, R.string.fund_ex_dividend),
    EX_DATE(R.string.fund_ex_date, R.string.fund_ex_dividend_dates),
    PAY_DATE(R.string.fund_pay_date, R.string.fund_ex_dividend_dates),
    PAYOUT(R.string.fund_payout, R.string.fund_ex_dividend),
    ESTIMATED_INCOME(R.string.fund_estimated_income, R.string.fund_ex_estimated_income),
    DIVIDEND_CAGR(R.string.fund_dividend_cagr, R.string.fund_ex_dividend_cagr),
    DIVIDEND_STREAK(R.string.fund_dividend_streak, R.string.fund_ex_dividend_streak),
    DIVIDEND_CUTS(R.string.fund_dividend_cuts, R.string.fund_ex_dividend_cuts),
    REC_MEAN(R.string.fund_rec_mean, R.string.fund_ex_recommendation),
    REC_KEY(R.string.fund_rec_key, R.string.fund_ex_recommendation),
    ANALYST_COUNT(R.string.fund_analyst_count, R.string.fund_ex_recommendation),
    TARGET_LOW(R.string.fund_target_low, R.string.fund_ex_targets),
    TARGET_MEAN(R.string.fund_target_mean, R.string.fund_ex_targets),
    TARGET_HIGH(R.string.fund_target_high, R.string.fund_ex_targets),
    INSIDERS(R.string.fund_insiders, R.string.fund_ex_ownership),
    INSTITUTIONS(R.string.fund_institutions, R.string.fund_ex_ownership),
    EXPENSE_RATIO(R.string.fund_expense_ratio, R.string.fund_ex_expense_ratio),
    TOTAL_ASSETS(R.string.fund_aum, R.string.fund_ex_aum),
    ETF_YIELD(R.string.fund_etf_yield, R.string.fund_ex_etf_yield),
    CIRCULATING_SUPPLY(R.string.fund_circulating_supply, R.string.fund_ex_crypto_supply),
    CRYPTO_VOLUME(R.string.fund_crypto_volume, R.string.fund_ex_crypto_supply),
}

/** Resolves a [Term] outside composition, for the row lists the cards build in one pass. */
internal fun Context.term(term: Term, value: String, signal: Boolean? = null): Metric =
    Metric(getString(term.title), value, term.explanation, signal)

/** The expandable fundamental cards, in the order the instrument type allows. */
@Composable
fun FundamentalsSection(detail: DetailUi, load: FundamentalsLoad) {
    when (load) {
        FundamentalsLoad.Loading -> Text(
            stringResource(R.string.fund_loading),
            style = MaterialTheme.typography.labelSmall,
            color = LocalPalette.current.text3,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        // Yahoo refused the gated endpoint: the cards stay out of the way instead of showing errors.
        FundamentalsLoad.Unavailable -> Unit
        is FundamentalsLoad.Ready -> {
            val f = load.fundamentals
            val context = LocalContext.current
            val type = f.type.ifBlank { detail.quote?.type.orEmpty() }
            // Re-read the clock while the screen is open, so the note about an old snapshot
            // disappears once a refresh lands instead of staying for the whole session.
            val now = rememberMinuteTick(f.fetchedAt)
            if (FundamentalsRules.isStale(f, now)) {
                Text(
                    stringResource(R.string.fund_stale, dateText(context, f.fetchedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalPalette.current.text3,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            // Per-share amounts and market values are quoted in the price currency (its major
            // unit); reported statements are always in the statement currency, which differs for
            // GBp, ZAc and ILA listings.
            val statements = f.statementCurrency
            val shares = detail.holding?.shares
            // Reported dates are exchange-local, so format them in the quote's own zone.
            val zone = exchangeZone(detail.quote)
            FundamentalsRules.cards(FundamentalsRules.instrument(detail.symbol, type)).forEach { card ->
                when (card) {
                    // The key statistics are one card of their own; see [KeyStatisticsCard].
                    FundamentalsCard.KEY_STATS -> Unit
                    FundamentalsCard.COMPANY -> f.company?.let { CompanyCard(it) }
                    FundamentalsCard.FINANCIALS -> f.financials?.let { FinancialsCard(it, f.currency, statements, zone, now) }
                    FundamentalsCard.DIVIDENDS -> f.dividends?.let { DividendsCard(it, f.currency, shares, zone) }
                    FundamentalsCard.ANALYSTS -> f.analysts?.let { AnalystsCard(it, f.currency) }
                    FundamentalsCard.EARNINGS -> f.earnings?.let { EarningsCard(it, f.currency, zone, now) }
                    FundamentalsCard.OWNERSHIP -> if (f.ownership != null || f.insiderTransactions.isNotEmpty()) {
                        OwnershipCard(f.ownership, f.insiderTransactions, f.currency)
                    }
                    FundamentalsCard.ETF -> f.etf?.let { EtfCard(it, statements) }
                    FundamentalsCard.INDEX -> IndexCard(f.stats)
                    FundamentalsCard.CRYPTO -> f.crypto?.let { CryptoCard(it, f.currency) }
                }
            }
        }
    }
}

/**
 * The one "Key statistics" card: the quote's Today figures first, then the fundamentals rows
 * (size, trading activity, 52-week range), then the quote groups fundamentals do not repeat.
 * It also shows while the fundamentals load or are unavailable, so the day's prices never
 * disappear, and a row the fundamentals card already shows is never listed twice.
 */
@Composable
fun KeyStatisticsCard(detail: DetailUi, load: FundamentalsLoad) {
    val context = LocalContext.current
    val ready = (load as? FundamentalsLoad.Ready)?.fundamentals
    val stats = ready?.stats
    val groups = remember(detail.stats, stats) { Ui.keyStats(detail.stats, stats) }
    val metrics = if (ready != null && stats != null) statsMetrics(context, stats, ready.currency) else emptyList()
    if (groups.isEmpty() && metrics.isEmpty()) return
    val today = groups.firstOrNull()
    val others = groups.drop(1)
    ExpandableCard(stringResource(R.string.fund_stats), initiallyExpanded = true) {
        today?.let { group ->
            GroupLabel(group.title)
            MetricList(group.rows.map { Metric(it.label, it.value, signal = it.up) })
        }
        if (metrics.isNotEmpty()) MetricList(metrics)
        others.forEach { group ->
            GroupLabel(group.title)
            MetricList(group.rows.map { Metric(it.label, it.value, signal = it.up) })
        }
    }
}

/** The current time, refreshed every minute while the detail screen stays open. */
@Composable
private fun rememberMinuteTick(key: Any?): Long {
    var now by remember(key) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(key) {
        while (true) {
            delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun ExpandableCard(
    title: String,
    subtitle: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(if (expanded) R.string.fund_collapse else R.string.fund_expand),
                    ) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    subtitle?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                // Decorative: the row itself is the accessible button.
                AppIcon(
                    if (expanded) R.drawable.ic_arrow_up else R.drawable.ic_arrow_down,
                    null,
                    Modifier.size(20.dp),
                    tint = LocalPalette.current.text3,
                )
            }
            if (expanded) Column(Modifier.padding(bottom = 14.dp), content = content)
        }
    }
}

@Composable
internal fun MetricList(rows: List<Metric>) {
    Column {
        rows.forEachIndexed { index, row ->
            if (index > 0) RowDivider()
            MetricRow(row)
        }
    }
}

@Composable
internal fun MetricRow(row: Metric) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        val labelModifier = if (row.explanation != null) {
            Modifier.weight(1f).clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.fund_metric_explain),
            ) { open = true }
        } else {
            Modifier.weight(1f)
        }
        Text(
            row.label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = labelModifier,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            row.value,
            style = MaterialTheme.typography.bodyLarge,
            color = row.signal?.let { trendColor(it) } ?: MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val explanation = row.explanation
    if (open && explanation != null) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(row.label) },
            text = { Text(stringResource(explanation), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
internal fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = LocalPalette.current.text3,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** A calendar day, e.g. "9 Sept 2026"; the caller only renders rows whose date is known. */
internal fun dateText(context: Context, millis: Long): String = DateUtils.formatDateTime(
    context,
    millis,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR,
)

/**
 * A reported calendar day (an earnings date, ex-date or pay date) as the source states it. Yahoo
 * sends these as exchange-local instants, so formatting them in the phone's zone can shift the
 * day (a 15:00Z report is the next day in Tokyo). The quote's own exchange zone keeps the
 * source's calendar day.
 */
internal fun reportedDateText(context: Context, millis: Long, zone: ZoneId): String {
    val format = android.text.format.DateFormat.getMediumDateFormat(context)
    format.timeZone = java.util.TimeZone.getTimeZone(zone)
    return format.format(java.util.Date(millis))
}
