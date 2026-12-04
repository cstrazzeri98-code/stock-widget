package io.github.sebytzr16.stockwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.DEFAULT_WATCHLIST_ID
import io.github.sebytzr16.stockwidget.core.DEFAULT_WATCHLIST_NAME
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.Watchlist
import io.github.sebytzr16.stockwidget.core.WidgetTheme
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.widget.WidgetAppearance
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfigCodec
import io.github.sebytzr16.stockwidget.core.widget.WidgetDensity
import io.github.sebytzr16.stockwidget.core.widget.WidgetEditAction
import io.github.sebytzr16.stockwidget.core.widget.WidgetEditState
import io.github.sebytzr16.stockwidget.core.widget.WidgetField
import io.github.sebytzr16.stockwidget.core.widget.WidgetPresets
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.widget.reduce
import io.github.sebytzr16.stockwidget.core.widget.supportedFields
import io.github.sebytzr16.stockwidget.core.widget.symbolLimit
import io.github.sebytzr16.stockwidget.core.widget.widgetConfigFor
import io.github.sebytzr16.stockwidget.repository
import io.github.sebytzr16.stockwidget.system.AppLockActivity
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.SearchUi
import io.github.sebytzr16.stockwidget.ui.settings.AppLockScreen
import io.github.sebytzr16.stockwidget.ui.theme.StockTheme
import org.json.JSONObject
import kotlin.math.roundToInt

class WidgetSetupActivity : AppLockActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val manager = AppWidgetManager.getInstance(this)
        val kind = WidgetKind.of(manager.getAppWidgetInfo(id))
        if (kind == null) {
            finish()
            return
        }

        val current = repository.user.value
        val initial = current.widgetConfigFor(id, kind.configKind)
        val original = initial.takeIf { id in current.widgetConfigs || id in current.widgets || id in current.widgetThemes }
        val readOnly = id in current.widgetConfigsRaw && id !in current.detachedWidgetIds
        val options = manager.getAppWidgetOptions(id)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
        setContent {
            val states = rememberSaveableStateHolder()
            AppLockContent { user, locked ->
                StockTheme(user.settings) {
                    if (locked) {
                        AppLockScreen(::unlockApp)
                    } else {
                        val market by repository.market.collectAsStateWithLifecycle()
                        states.SaveableStateProvider(id) {
                            SetupScreen(vm, kind, user, market, initial, original, readOnly, width, height, onClose = ::finish) { config ->
                                repository.setWidgetConfig(config)
                                WidgetRenderer.render(this, manager, kind, id)
                                setResult(RESULT_OK, result)
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        fun intent(context: Context, widgetId: Int): Intent =
            Intent(context, WidgetSetupActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                .setData(Uri.parse("stockwidget://widget/$widgetId"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupScreen(
    vm: AppViewModel, kind: WidgetKind, user: UserData, market: MarketData, initial: WidgetConfig,
    original: WidgetConfig?, readOnly: Boolean, width: Int?, height: Int?, onClose: () -> Unit,
    onSave: (WidgetConfig) -> Unit,
) {
    val saver = Saver<WidgetEditState, String>(
        save = { WidgetConfigCodec.encode(it.draft).toString() },
        restore = { json -> WidgetConfigCodec.decode(initial.appWidgetId, JSONObject(json))?.let { WidgetEditState(original, it) } },
    )
    var state by rememberSaveable(stateSaver = saver) { mutableStateOf(WidgetEditState(original, initial)) }
    val draft = state.draft
    val query by vm.query.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    fun edit(config: WidgetConfig) { state = state.reduce(WidgetEditAction.Edit(config)) }
    fun cancel() {
        state = state.reduce(WidgetEditAction.Cancel)
        onClose()
    }
    BackHandler(onBack = ::cancel)
    DisposableEffect(vm) { onDispose { vm.query.value = "" } }

    val presets = WidgetPresets.ALL.filter { it.kind == kind.configKind }
    val preset = WidgetPresets.byId(draft.presetId) ?: presets.first()
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.widget_setup_title)) }) },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = ::cancel) { Text(stringResource(R.string.cancel)) }
                Button(
                    enabled = !readOnly && state.canSave,
                    onClick = {
                        val next = state.reduce(WidgetEditAction.Save)
                        state = next
                        next.configToSave?.let(onSave)
                    },
                ) { Text(stringResource(R.string.widget_setup_save)) }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Section(R.string.widget_setup_preview)
                WidgetPreview(kind, draft, user, market, width ?: preset.minWidthDp, height ?: preset.previewHeight(), thumbnail = false)
                if (readOnly) Text(stringResource(R.string.widget_setup_read_only))
            }
            if (!readOnly) {
                item {
                    Section(R.string.widget_setup_presets)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { template ->
                            OutlinedCard(onClick = { edit(template.applyTo(draft)) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = draft.presetId == template.id, onClick = null, modifier = Modifier.padding(8.dp))
                                    Text(stringResource(template.nameRes), modifier = Modifier.padding(end = 12.dp))
                                }
                                val thumbnail = template.applyTo(draft.copy(source = template.source))
                                WidgetPreview(kind, thumbnail, user, market, template.minWidthDp, template.previewHeight(), thumbnail = true)
                            }
                        }
                    }
                }
                item {
                    Section(R.string.widget_setup_content)
                    SourcePicker(kind, draft.source) { edit(draft.copy(source = it)) }
                    (draft.source as? WidgetSource.Watchlist)?.let { chosen ->
                        WatchlistPicker(user.watchlists, chosen.id) { id ->
                            edit(draft.copy(source = WidgetSource.Watchlist(id)))
                        }
                    }
                }
                if (draft.source is WidgetSource.Symbols) {
                    symbolPicker(query, search, { vm.query.value = it }, draft.source.symbols, user, kind.configKind.symbolLimit()) {
                        edit(draft.copy(source = WidgetSource.Symbols(it)))
                    }
                }
                item { Section(R.string.widget_setup_fields) }
                items(draft.supportedFields().filter { it != WidgetField.CHART }.sortedBy { it.ordinal }) { field ->
                    Toggle(stringResource(field.labelRes()), field in draft.fields) { checked ->
                        edit(draft.copy(fields = if (checked) draft.fields + field else draft.fields - field, presetId = null))
                    }
                }
                item {
                    Section(R.string.widget_setup_appearance)
                    AppearanceEditor(draft.appearance, WidgetField.CHART in draft.supportedFields(),
                        draft.appearance.showChart && WidgetField.CHART in draft.fields,
                        onAppearance = { edit(draft.copy(appearance = it)) },
                        onChart = { checked ->
                            edit(draft.copy(
                                fields = if (checked) draft.fields + WidgetField.CHART else draft.fields - WidgetField.CHART,
                                appearance = draft.appearance.copy(showChart = checked),
                                presetId = null,
                            ))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcePicker(kind: WidgetKind, active: WidgetSource, onChange: (WidgetSource) -> Unit) {
    val options = buildList<Pair<WidgetSource, Int>> {
        add((active as? WidgetSource.Symbols ?: WidgetSource.Symbols(emptyList())) to R.string.widget_source_symbols)
        add((active as? WidgetSource.Watchlist ?: WidgetSource.Watchlist()) to R.string.widget_source_watchlist)
        add(WidgetSource.Portfolio to R.string.widget_name_portfolio)
        add(WidgetSource.Indices to R.string.indices)
        // Movers only fit a strip or a list; a single tile cannot show a ranked list.
        if (kind == WidgetKind.STRIP || kind == WidgetKind.LIST) {
            add((active as? WidgetSource.Movers ?: WidgetSource.Movers()) to R.string.movers_title)
        }
    }
    Chips(options, active, onChange)
    (active as? WidgetSource.Movers)?.let { movers ->
        val selected = MoverCategory.of(movers.category) ?: MoverCategory.GAINERS
        Chips(MoverCategory.entries.map { it to moverCategoryLabel(it) }, selected) { category ->
            onChange(WidgetSource.Movers(category.name.lowercase()))
        }
    }
}

private fun LazyListScope.symbolPicker(
    query: String, search: SearchUi, onQuery: (String) -> Unit,
    selected: List<String>, user: UserData, limit: Int, onChange: (List<String>) -> Unit,
) {
    item(key = "symbol-search") {
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), label = {
            Text(stringResource(R.string.setup_search_hint))
        }, singleLine = true)
        if (query.isNotBlank() && search.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    val results = search.results.takeIf { search.query == query.trim() }.orEmpty()
    val names = (user.items + results.map { WatchItem(it.symbol, it.name) }).associate { it.symbol to it.name }
    val choices = (selected + if (query.isBlank()) user.items.map { it.symbol } else results.map { it.symbol }).distinct()
    item(key = "symbol-search-status") {
        when {
            query.isBlank() && choices.isEmpty() -> Text(stringResource(R.string.setup_empty))
            query.isNotBlank() && search.failed -> Text(stringResource(R.string.search_offline_text))
            query.isNotBlank() && !search.loading && search.query == query.trim() && results.isEmpty() ->
                Text(stringResource(R.string.search_none_title, search.query))
            else -> Unit
        }
    }
    items(choices, key = { "symbol:$it" }) { symbol ->
        val checked = symbol in selected
        Toggle(displaySymbol(symbol), checked, enabled = checked || limit == 1 || selected.size < limit,
            subtitle = names[symbol]) {
            onChange(when {
                !it -> selected - symbol
                limit == 1 -> listOf(symbol)
                else -> selected + symbol
            })
        }
    }
}

@Composable
private fun AppearanceEditor(
    appearance: WidgetAppearance, chartSupported: Boolean, showChart: Boolean,
    onAppearance: (WidgetAppearance) -> Unit, onChart: (Boolean) -> Unit,
) {
    Text(stringResource(R.string.widget_theme))
    Chips(
        listOf(
            WidgetTheme.SYSTEM to R.string.theme_system, WidgetTheme.LIGHT to R.string.theme_light,
            WidgetTheme.DARK to R.string.theme_dark, WidgetTheme.BLACK to R.string.theme_black,
        ), appearance.theme,
    ) { onAppearance(appearance.copy(theme = it)) }
    ColorInput(R.string.widget_setup_background, appearance.backgroundArgb) { onAppearance(appearance.copy(backgroundArgb = it)) }
    ColorInput(R.string.widget_setup_text, appearance.textArgb) { onAppearance(appearance.copy(textArgb = it)) }
    Text(stringResource(R.string.widget_setup_opacity, appearance.opacity))
    CommitSlider(appearance.opacity.toFloat(), 0f..100f) { onAppearance(appearance.copy(opacity = it.roundToInt())) }
    Text(stringResource(R.string.widget_setup_corner, appearance.cornerRadiusDp))
    CommitSlider(appearance.cornerRadiusDp.toFloat(), 0f..48f) { onAppearance(appearance.copy(cornerRadiusDp = it.roundToInt())) }
    Text(stringResource(R.string.widget_setup_scale, (appearance.textScale * 100).roundToInt()))
    CommitSlider(appearance.textScale, WidgetAppearance.MIN_TEXT_SCALE..WidgetAppearance.MAX_TEXT_SCALE) {
        onAppearance(appearance.copy(textScale = it))
    }
    Text(stringResource(R.string.widget_setup_density))
    Chips(listOf(WidgetDensity.COMFORTABLE to R.string.widget_density_comfortable, WidgetDensity.COMPACT to R.string.widget_density_compact),
        appearance.density) { onAppearance(appearance.copy(density = it)) }
    if (chartSupported) Toggle(stringResource(R.string.widget_field_chart), showChart, onChange = onChart)
}

@Composable
private fun ColorInput(label: Int, color: Int?, onChange: (Int?) -> Unit) {
    val initial = color?.toUInt()?.toString(16)?.uppercase()?.padStart(8, '0').orEmpty()
    var text by rememberSaveable { mutableStateOf(initial) }
    LaunchedEffect(color) {
        if (parseColor(text) != color) text = initial
    }
    OutlinedTextField(
        text,
        { entered ->
            text = entered
            if (entered.isBlank()) onChange(null) else parseColor(entered)?.let(onChange)
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        supportingText = { Text(stringResource(R.string.widget_setup_color_hint)) },
        isError = text.isNotBlank() && parseColor(text) == null,
        singleLine = true,
    )
}

/** Commits only when the drag ends, so the preview is not rebuilt on every pixel. */
@Composable
private fun CommitSlider(value: Float, valueRange: ClosedFloatingPointRange<Float>, onCommit: (Float) -> Unit) {
    var pending by remember { mutableStateOf<Float?>(null) }
    Slider(
        value = pending ?: value,
        onValueChange = { pending = it },
        onValueChangeFinished = {
            pending?.let(onCommit)
            pending = null
        },
        valueRange = valueRange,
    )
}

private fun parseColor(input: String): Int? {
    val hex = input.trim().removePrefix("#")
    val parsed = hex.toUIntOrNull(16) ?: return null
    return when (hex.length) {
        6 -> (parsed or 0xFF000000u).toInt()
        8 -> parsed.toInt()
        else -> null
    }
}

@Composable
private fun <T> Chips(options: List<Pair<T, Int>>, selected: T, onChange: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = value == selected, onClick = { onChange(value) }, label = { Text(stringResource(label)) })
        }
    }
}

/** Picks which of the user's named lists a watchlist widget shows. */
@Composable
private fun WatchlistPicker(lists: List<Watchlist>, selected: String, onPick: (String) -> Unit) {
    if (lists.size <= 1) return
    val localizedDefault = stringResource(R.string.watchlist_default_name)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        lists.forEach { list ->
            FilterChip(
                selected = list.id == selected,
                onClick = { onPick(list.id) },
                label = {
                    Text(if (list.id == DEFAULT_WATCHLIST_ID && list.name == DEFAULT_WATCHLIST_NAME) localizedDefault else list.name)
                },
            )
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, enabled: Boolean = true, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Column {
            Text(label)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Section(label: Int) = Text(stringResource(label), style = MaterialTheme.typography.titleMedium)

private fun WidgetField.labelRes(): Int = when (this) {
    WidgetField.PRICE -> R.string.widget_field_price
    WidgetField.CHANGE_ABS -> R.string.widget_field_change
    WidgetField.CHANGE_PCT -> R.string.widget_field_change_percent
    WidgetField.GAIN_ABS -> R.string.widget_field_gain
    WidgetField.GAIN_PCT -> R.string.widget_field_gain_percent
    WidgetField.OPEN -> R.string.widget_field_open
    WidgetField.PREV_CLOSE -> R.string.widget_field_previous
    WidgetField.HIGH_LOW -> R.string.widget_field_range
    WidgetField.VOLUME -> R.string.widget_field_volume
    WidgetField.MARKET_STATUS -> R.string.widget_field_status
    WidgetField.CHART -> R.string.widget_field_chart
    WidgetField.TIMESTAMP -> R.string.widget_field_timestamp
}

private fun moverCategoryLabel(category: MoverCategory): Int = when (category) {
    MoverCategory.TRENDING -> R.string.movers_trending
    MoverCategory.GAINERS -> R.string.movers_gainers
    MoverCategory.LOSERS -> R.string.movers_losers
    MoverCategory.MOST_ACTIVE -> R.string.movers_most_active
}
