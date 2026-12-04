package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Mover
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.MoversSnapshot
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.SortMode
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.Watchlist
import io.github.sebytzr16.stockwidget.core.WidgetTheme
import io.github.sebytzr16.stockwidget.core.moversKey
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRenderingTest {
    @Test
    fun alternatePresetsUseExistingWidgetKindsAndLayouts() {
        val compact = WidgetPresets.byId("single.compact")!!
        val minimal = WidgetPresets.byId("single.minimal")!!
        val global = WidgetPresets.byId("strip.indices")!!
        assertEquals(10, WidgetPresets.ALL.map { it.id }.toSet().size)
        assertEquals(WidgetKind.SINGLE, compact.kind)
        // The editor cannot resize a placed widget, so a preset must match its provider's size.
        assertEquals(180 to 40, compact.minWidthDp to compact.minHeightDp)
        assertEquals(WidgetDensity.COMPACT, compact.appearance.density)
        assertEquals(setOf(WidgetField.PRICE), minimal.fields)
        assertFalse(minimal.appearance.showChart)
        assertEquals(WidgetKind.STRIP, global.kind)
        assertEquals(WidgetSource.Indices, global.source)
        val picks = WidgetSource.Symbols(listOf("MSFT"))
        assertEquals(picks, compact.applyTo(WidgetConfig.create(7, WidgetKind.SINGLE, picks)).source)
    }

    @Test
    fun tileIsASingleTwoByOneQuoteBlock() {
        val tile = requireNotNull(WidgetPresets.forKind(WidgetKind.TILE))
        assertEquals("tile.default", tile.id)
        assertEquals(110 to 40, tile.minWidthDp to tile.minHeightDp)
        assertEquals(setOf(WidgetField.PRICE, WidgetField.CHANGE_PCT), tile.fields)
        assertEquals(1, WidgetKind.TILE.symbolLimit())
        // Only quote fields, never a chart or detail line: the tile has no room for either.
        val config = WidgetConfig.create(15, WidgetKind.TILE, WidgetSource.Symbols(listOf("AAPL")))
        assertEquals(setOf(WidgetField.PRICE, WidgetField.CHANGE_ABS, WidgetField.CHANGE_PCT), config.supportedFields())
        assertEquals(
            listOf("AAPL"),
            widgetRenderModel(config, UserData(), MarketData()).rows.map { it.symbol },
        )
        // Its own provider, so it round-trips through the codec like every other kind.
        assertEquals(config, WidgetConfigCodec.decode(15, WidgetConfigCodec.encode(config)))
    }

    @Test
    fun v1ChartTemplateGainsAbsoluteChangeOnceAndIsNeverRewrittenOnRead() {
        val preset = WidgetPresets.byId("chart.default")!!
        val oldFields = preset.fields - WidgetField.CHANGE_ABS
        val old = JSONObject()
            .put("v", 1)
            .put("k", "CHART")
            .put("src", JSONObject().put("t", "symbols").put("l", JSONArray().put("MSFT")))
            .put("f", JSONArray(oldFields.map { it.name }))
            .put("preset", "chart.default")
        val migrated = WidgetConfigCodec.decode(5, old)!!
        assertEquals(preset.fields, migrated.fields)
        assertEquals(WidgetConfig.CURRENT_VERSION, migrated.version)
        // The upgrade is remembered by the version, so decoding it again changes nothing.
        assertEquals(migrated, WidgetConfigCodec.decode(5, JSONObject(WidgetConfigCodec.encode(migrated).toString())))
        // A config the user edited (preset cleared, fields removed) is not "fixed".
        val edited = JSONObject(old.toString()).put("preset", JSONObject.NULL)
        assertEquals(oldFields, WidgetConfigCodec.decode(5, edited)!!.fields)
        // Reading a stored config never rewrites it, so the draft in the editor matches the file.
        val stored = WidgetConfig.create(6, WidgetKind.CHART, WidgetSource.Symbols(listOf("MSFT")))
            .copy(fields = oldFields)
        assertEquals(stored, UserData(widgetConfigs = mapOf(6 to stored)).widgetConfigFor(6, WidgetKind.CHART))
    }

    @Test
    fun everyKindHasPresetsSizedLikeItsProvider() {
        val kinds = WidgetKind.entries.filter { it != WidgetKind.LEGACY_UNKNOWN }
        assertEquals(7, kinds.size)
        kinds.forEach { kind ->
            val default = requireNotNull(WidgetPresets.forKind(kind)) { "no default preset for $kind" }
            assertEquals(default, WidgetPresets.byId(default.id))
            val (width, height) = providerSize(kind)
            WidgetPresets.ALL.filter { it.kind == kind }.forEach { preset ->
                assertEquals("${preset.id} width vs provider", width, preset.minWidthDp)
                assertEquals("${preset.id} height vs provider", height, preset.minHeightDp)
            }
        }
    }

    @Test
    fun systemTextKeepsResourcesBeforeAndroid12AndSurfacesStayOpaque() {
        assertTrue(keepsResourceTextColor(WidgetTheme.SYSTEM, customColors = false, sdkInt = 26, trend = null))
        assertTrue(keepsResourceTextColor(WidgetTheme.SYSTEM, customColors = false, sdkInt = 30, trend = null))
        assertFalse(keepsResourceTextColor(WidgetTheme.SYSTEM, customColors = false, sdkInt = 31, trend = null))
        assertFalse(keepsResourceTextColor(WidgetTheme.SYSTEM, customColors = true, sdkInt = 26, trend = null))
        assertFalse(keepsResourceTextColor(WidgetTheme.SYSTEM, customColors = false, sdkInt = 26, trend = true))
        assertFalse(keepsResourceTextColor(WidgetTheme.DARK, customColors = false, sdkInt = 26, trend = null))

        val theme = 0xFF1C1F1E.toInt()
        val translucent = 0x80FF0000.toInt()
        val surface = widgetSurfaceColor(translucent, 100, theme)
        assertEquals(0xFF, (surface ushr 24) and 0xFF)
        assertEquals(compositeWidgetColor(translucent, theme), surface)
        // Opacity 0 leaves the theme surface: the wallpaper never shows through behind the text.
        assertEquals(theme, widgetSurfaceColor(null, 0, theme))
        assertEquals(0xFF000000.toInt(), widgetSurfaceColor(null, 100, 0xFF000000.toInt()))
        // Text picked against a see-through surface is rejected against what is really painted.
        assertEquals(0xFFA6ACA9.toInt(), readableWidgetText(0x66141415, theme, 0xFFA6ACA9.toInt()))
    }

    @Test
    fun rowsWithoutAPriceShowTheirNameOrALoadingHint() {
        assertEquals("Apple", WidgetQuoteRow("AAPL", "Apple", null).nameOrLoading("Loading"))
        assertEquals("Loading", WidgetQuoteRow("AAPL", null, null).nameOrLoading("Loading"))
        assertEquals("Apple", WidgetQuoteRow("AAPL", "Apple", Quote("AAPL")).nameOrLoading("Loading"))
        assertNull(WidgetQuoteRow("AAPL", "Apple", Quote("AAPL", price = 200.0)).nameOrLoading("Loading"))
    }

    @Test
    fun contrastFallbackUsesThemeTextAndHandlesAlpha() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val theme = 0xFF141615.toInt()
        assertEquals(21.0, contrastRatio(black, white), 0.001)
        assertEquals(theme, readableWidgetText(0xFFBBBBBB.toInt(), white, theme))
        assertEquals(black, readableWidgetText(black, white, theme))
        assertEquals(white, readableWidgetText(0x66000000, black, theme))
        val effective = compositeWidgetColor(0x80000000.toInt(), white)
        assertEquals(0xFF7F7F7F.toInt(), effective)
        assertTrue(contrastRatio(readableWidgetText(null, effective, theme), effective) >= 4.5)
    }

    @Test
    fun renderModelUsesCachedQuotesAndAppliesSourceFieldsAndLimits() {
        val user = UserData(items = listOf(WatchItem("MSFT", "Microsoft")), settings = Settings(indices = listOf("^IXIC")))
        val cached = Quote("MSFT", price = 222.2)
        val market = MarketData(quotes = mapOf("MSFT" to cached))
        val config = WidgetConfig.create(9, WidgetKind.TWO, WidgetSource.Symbols(listOf("AAPL", "AAPL", "MSFT", "NVDA")))
            .let { it.copy(appearance = it.appearance.copy(theme = WidgetTheme.BLACK, showChart = false)) }
        val explicit = widgetRenderModel(config, user, market)
        assertEquals(listOf("AAPL", "MSFT"), explicit.rows.map { it.symbol })
        assertNull(explicit.rows.first().quote)
        assertEquals(WidgetQuoteRow("MSFT", "Microsoft", cached), explicit.rows.last())
        assertEquals(config.appearance, explicit.appearance)
        assertFalse(explicit.showChart)
        val watchlist = WidgetConfig.create(10, WidgetKind.LIST)
        assertEquals("MSFT", widgetRenderModel(watchlist, user, market).rows.single().symbol)
        val indices = WidgetConfig.create(11, WidgetKind.STRIP, WidgetSource.Indices)
            .copy(fields = setOf(WidgetField.PRICE, WidgetField.VOLUME, WidgetField.CHART))
        val strip = widgetRenderModel(indices, user, market)
        assertEquals("^IXIC", strip.rows.single().symbol)
        assertEquals(setOf(WidgetField.PRICE), strip.fields)
        val movers = widgetRenderModel(indices.copy(source = WidgetSource.Movers()), user, market)
        assertTrue(movers.moversUnavailable)
        assertTrue(movers.rows.isEmpty())
        assertTrue(widgetRenderModel(WidgetConfig.create(12, WidgetKind.PORTFOLIO), user, market).portfolioSummary)
    }

    @Test
    fun listWidgetRowsFollowTheAppsPinsAndSortInsideItsOwnList() {
        val user = UserData(
            items = listOf(
                WatchItem("MSFT", "Microsoft", pinned = true),
                WatchItem("AAPL", "Apple"),
                WatchItem("NVDA", "Nvidia"),
            ),
            watchlists = listOf(
                Watchlist("default", "Watchlist", listOf("NVDA")),
                Watchlist("tech", "Tech", listOf("MSFT", "NVDA", "AAPL")),
            ),
            activeWatchlistId = "default",
            settings = Settings(sort = SortMode.NAME),
        )
        // The pinned stock stays first; the rest follow the active sort, and the widget's own
        // list (not the active one) decides which symbols are present.
        val rows = widgetRenderModel(
            WidgetConfig.create(13, WidgetKind.LIST, WidgetSource.Watchlist("tech")),
            user,
            MarketData(),
        ).rows.map { it.symbol }
        assertEquals(listOf("MSFT", "AAPL", "NVDA"), rows)
    }

    @Test
    fun moversWidgetRendersTheCachedCategoryInProviderOrder() {
        val snapshot = MoversSnapshot(
            region = MoverRegion.US,
            category = MoverCategory.GAINERS,
            items = listOf(
                Mover("XYZ", "XYZ Corp", 5.0, 2.0, 1_000L, MoverCategory.GAINERS),
                Mover("ABC", "ABC Inc", 9.0, 1.0, 2_000L, MoverCategory.GAINERS),
            ),
            fetchedAt = 1L,
            universeLabel = "United States",
        )
        val market = MarketData(
            movers = mapOf(moversKey(MoverRegion.US, MoverCategory.GAINERS) to snapshot),
        )
        val model = widgetRenderModel(
            WidgetConfig.create(14, WidgetKind.STRIP, WidgetSource.Movers("gainers")),
            UserData(),
            market,
        )
        assertFalse(model.moversUnavailable)
        assertEquals(listOf("XYZ", "ABC"), model.rows.map { it.symbol })
    }

    @Test
    fun onlySaveEmitsTheEditedConfig() {
        val original = WidgetConfig.create(5, WidgetKind.SINGLE, WidgetSource.Symbols(listOf("MSFT")))
        val changed = original.copy(source = WidgetSource.Symbols(listOf("AAPL")))
        val draft = WidgetEditState(original, original).reduce(WidgetEditAction.Edit(changed))
        assertNull(draft.configToSave)
        assertEquals(original, draft.original)
        val cancelled = draft.reduce(WidgetEditAction.Cancel)
        assertTrue(cancelled.closed)
        assertEquals(original, cancelled.draft)
        assertNull(cancelled.configToSave)
        assertEquals(cancelled, cancelled.reduce(WidgetEditAction.Save))
        val saved = draft.reduce(WidgetEditAction.Save)
        assertTrue(saved.closed)
        assertEquals(changed, saved.configToSave)
    }

    @Test
    fun newWidgetCanCancelWithoutSavingAndNeedsAnExplicitPick() {
        val original = WidgetConfig.create(5, WidgetKind.SINGLE)
        val new = WidgetEditState(null, original)
        assertEquals(new, new.reduce(WidgetEditAction.Save))
        assertTrue(new.reduce(WidgetEditAction.Cancel).closed)
        val picked = new.reduce(WidgetEditAction.Edit(original.copy(source = WidgetSource.Symbols(listOf("MSFT")))))
        assertNull(picked.reduce(WidgetEditAction.Cancel).configToSave)
        assertEquals(picked.draft, picked.reduce(WidgetEditAction.Save).configToSave)
    }
}

/** minWidth/minHeight the launcher provider for [kind] declares, read from its info XML. */
private fun providerSize(kind: WidgetKind): Pair<Int, Int> {
    val name = "widget_${kind.name.lowercase()}_info.xml"
    val file = listOf("src/main/res/xml", "app/src/main/res/xml", "../app/src/main/res/xml")
        .map { File(it, name) }
        .firstOrNull { it.isFile }
        ?: error("$name not found (working directory ${File(".").absolutePath})")
    val xml = file.readText()
    fun size(attribute: String): Int = Regex("android:$attribute=\"(\\d+)dp\"").find(xml)
        ?.groupValues?.get(1)?.toInt()
        ?: error("$name declares no android:$attribute")
    return size("minWidth") to size("minHeight")
}
