package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.tools.Scenario
import io.github.sebytzr16.stockwidget.core.tools.ScenarioInput
import io.github.sebytzr16.stockwidget.core.tools.ScenarioResult
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.components.SwitchRow
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlin.math.roundToInt

/** Three user-editable scenarios (low, base, high) with a nominal projection chart. */
@Composable
fun ScenarioScreen(vm: AppViewModel, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val home = user.settings.homeCurrency
    var start by rememberSaveable { mutableStateOf(10_000.0) }
    var monthly by rememberSaveable { mutableStateOf(200.0) }
    var years by rememberSaveable { mutableIntStateOf(20) }
    var lowGrowth by rememberSaveable { mutableStateOf(2.5) }
    var growth by rememberSaveable { mutableStateOf(5.0) }
    var highGrowth by rememberSaveable { mutableStateOf(7.5) }
    var dividend by rememberSaveable { mutableStateOf(2.0) }
    var inflation by rememberSaveable { mutableStateOf(2.0) }
    var reinvest by rememberSaveable { mutableStateOf(true) }

    val base = ScenarioInput(
        startBalance = start,
        monthlyContribution = monthly,
        years = years,
        annualGrowthPercent = growth,
        dividendYieldPercent = dividend,
        reinvestDividends = reinvest,
        annualInflationPercent = inflation,
    )
    val inputs = listOf(
        base.copy(annualGrowthPercent = lowGrowth),
        base.copy(annualGrowthPercent = growth),
        base.copy(annualGrowthPercent = highGrowth),
    )
    val results = remember(start, monthly, years, lowGrowth, growth, highGrowth, dividend, inflation, reinvest) {
        inputs.map(Scenario::run)
    }
    val labels = listOf(
        stringResource(R.string.scenario_low),
        stringResource(R.string.scenario_base),
        stringResource(R.string.scenario_high),
    )
    val colors = listOf(
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
    )

    ToolsScaffold(stringResource(R.string.tools_scenario), onBack) { padding ->
        ToolsPage(padding) {
            SectionCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.scenario_chart_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    InfoTerm("estimate")
                }
                MultiLineChart(
                    lines = results.mapIndexed { i, result ->
                        ChartLine(result.points.map { it.nominal }, colors[i])
                    },
                    modifier = Modifier.fillMaxWidth().height(200.dp).padding(top = 8.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    results.forEachIndexed { i, _ ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("●", style = MaterialTheme.typography.labelSmall, color = colors[i])
                            Text(labels[i], style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }

            GroupLabel(stringResource(R.string.scenario_inputs))
            SectionCard {
                NumberField(stringResource(R.string.scenario_start_balance), Fmt.plain(start)) { start = it }
                NumberField(
                    stringResource(R.string.scenario_monthly),
                    Fmt.plain(monthly),
                    modifier = Modifier.padding(top = 8.dp),
                ) { monthly = it }
                SliderRow(
                    title = stringResource(R.string.scenario_years),
                    value = years.toDouble(),
                    range = 1.0..40.0,
                    display = stringResource(R.string.scenario_years_value, years),
                ) { years = it.roundToInt().coerceIn(1, 40) }
                SliderRow(
                    title = stringResource(R.string.scenario_growth_named, labels[0]),
                    value = lowGrowth,
                    range = 0.0..15.0,
                    display = percentText(lowGrowth),
                ) { lowGrowth = it }
                SliderRow(
                    title = stringResource(R.string.scenario_growth_named, labels[1]),
                    value = growth,
                    range = 0.0..15.0,
                    display = percentText(growth),
                ) { growth = it }
                SliderRow(
                    title = stringResource(R.string.scenario_growth_named, labels[2]),
                    value = highGrowth,
                    range = 0.0..15.0,
                    display = percentText(highGrowth),
                ) { highGrowth = it }
                SliderRow(
                    title = stringResource(R.string.scenario_dividend),
                    value = dividend,
                    range = 0.0..10.0,
                    display = percentText(dividend),
                ) { dividend = it }
                SliderRow(
                    title = stringResource(R.string.scenario_inflation),
                    value = inflation,
                    range = 0.0..10.0,
                    display = percentText(inflation),
                ) { inflation = it }
                SwitchRow(
                    stringResource(R.string.scenario_reinvest),
                    stringResource(R.string.scenario_reinvest_hint),
                    reinvest,
                ) { reinvest = it }
            }

            GroupLabel(stringResource(R.string.scenario_results))
            results.forEachIndexed { i, result ->
                ResultCard(labels[i], result, home, colors[i], Modifier.padding(top = 8.dp))
            }

            Text(
                stringResource(R.string.scenario_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = LocalPalette.current.text3,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp),
            )
        }
    }
}

@Composable
private fun ResultCard(
    label: String,
    result: ScenarioResult,
    home: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    SectionCard(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.scenario_final_nominal),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Fmt.money(result.finalNominal, home), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.scenario_final_real),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Fmt.money(result.finalReal, home), style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(
            stringResource(
                R.string.scenario_totals,
                Fmt.money(result.totalContributions, home),
                Fmt.money(result.totalDividends, home),
                Fmt.money(result.totalGrowth, home),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            stringResource(R.string.scenario_assumptions, percentText(result.input.annualGrowthPercent), percentText(result.input.annualInflationPercent)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
