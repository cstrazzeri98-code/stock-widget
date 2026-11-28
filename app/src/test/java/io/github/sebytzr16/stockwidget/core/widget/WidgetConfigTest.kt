package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WidgetTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetConfigTest {

    @Test
    fun legacyUserDataMigratesToConfigs() {
        val legacy = JSONObject()
            .put("v", 1)
            .put("widgets", JSONObject().put("42", JSONArray().put("AAPL").put("MSFT")))
            .put("wthemes", JSONObject().put("42", "BLACK").put("43", "LIGHT"))
        val decoded = Codec.decodeUser(legacy.toString())

        assertEquals(
            WidgetConfig(
                appWidgetId = 42,
                kind = WidgetKind.LEGACY_UNKNOWN,
                source = WidgetSource.Symbols(listOf("AAPL", "MSFT")),
                appearance = WidgetAppearance(theme = WidgetTheme.BLACK, showChart = false),
                presetId = null,
            ),
            decoded.widgetConfigs[42],
        )
        // A theme-only id (list/portfolio widget) keeps its theme and an empty symbol list.
        assertEquals(
            WidgetConfig(
                appWidgetId = 43,
                kind = WidgetKind.LEGACY_UNKNOWN,
                source = WidgetSource.Symbols(emptyList()),
                appearance = WidgetAppearance(theme = WidgetTheme.LIGHT, showChart = false),
                presetId = null,
            ),
            decoded.widgetConfigs[43],
        )
        assertEquals(setOf(42, 43), decoded.widgetConfigs.keys)
        assertTrue(decoded.widgetConfigsRaw.isEmpty())
        // The legacy maps themselves are untouched: rendering and a downgrade use them as before.
        assertEquals(listOf("AAPL", "MSFT"), decoded.widgets[42])
        assertEquals(WidgetTheme.LIGHT, decoded.widgetThemes[43])

        // Once saved, the file carries both shapes and decodes to the same data.
        val saved = Codec.decodeUser(Codec.encodeUser(decoded))
        assertEquals(decoded, saved)
        assertTrue(saved.widgetConfigsRaw.isEmpty())
    }

    @Test
    fun configsRoundTripWithEverySourceAndAppearance() {
        val configs = mapOf(
            5 to WidgetConfig(
                version = 1,
                appWidgetId = 5,
                kind = WidgetKind.TWO,
                source = WidgetSource.Symbols(listOf("AAPL", "MSFT")),
                fields = setOf(WidgetField.PRICE, WidgetField.CHART, WidgetField.HIGH_LOW),
                appearance = WidgetAppearance(
                    theme = WidgetTheme.DARK,
                    backgroundArgb = 0xFF102030.toInt(),
                    textArgb = 0xFFFFFFFF.toInt(),
                    opacity = 80,
                    cornerRadiusDp = 18,
                    textScale = 1.15f,
                    density = WidgetDensity.COMPACT,
                    showChart = true,
                ),
                presetId = "two.default",
            ),
            6 to WidgetConfig(appWidgetId = 6, kind = WidgetKind.LIST, source = WidgetSource.Watchlist()),
            7 to WidgetConfig(appWidgetId = 7, kind = WidgetKind.PORTFOLIO, source = WidgetSource.Portfolio),
            8 to WidgetConfig(appWidgetId = 8, kind = WidgetKind.STRIP, source = WidgetSource.Indices),
            9 to WidgetConfig(
                appWidgetId = 9,
                kind = WidgetKind.CHART,
                source = WidgetSource.Movers("gainers"),
                presetId = "chart.default",
            ),
        )
        val user = UserData(
            widgets = mapOf(5 to listOf("AAPL", "MSFT")),
            widgetThemes = mapOf(5 to WidgetTheme.DARK),
            widgetConfigs = configs,
        )
        val decoded = Codec.decodeUser(Codec.encodeUser(user))
        assertEquals(configs, decoded.widgetConfigs)
        assertEquals(user, decoded)
    }

    @Test
    fun eachKindStartsWithTodaysLook() {
        val list = WidgetConfig.create(1, WidgetKind.LIST)
        assertEquals(WidgetSource.Watchlist(), list.source)
        assertEquals("list.default", list.presetId)
        assertEquals(
            setOf(
                WidgetField.PRICE, WidgetField.CHANGE_PCT, WidgetField.OPEN, WidgetField.PREV_CLOSE,
                WidgetField.CHART, WidgetField.TIMESTAMP,
            ),
            list.fields,
        )
        assertEquals(WidgetTheme.SYSTEM, list.appearance.theme)
        assertEquals(100, list.appearance.opacity)
        assertEquals(24, list.appearance.cornerRadiusDp)
        assertEquals(1f, list.appearance.textScale)
        assertTrue(list.appearance.showChart)

        val strip = WidgetConfig.create(2, WidgetKind.STRIP)
        assertEquals(WidgetSource.Symbols(emptyList()), strip.source)
        assertEquals("strip.default", strip.presetId)
        assertEquals(setOf(WidgetField.PRICE, WidgetField.CHANGE_PCT), strip.fields)
        assertFalse(strip.appearance.showChart)

        val portfolio = WidgetConfig.create(3, WidgetKind.PORTFOLIO)
        assertEquals(WidgetSource.Portfolio, portfolio.source)
        assertEquals("portfolio.default", portfolio.presetId)
        assertEquals(
            setOf(
                WidgetField.PRICE, WidgetField.CHANGE_ABS, WidgetField.CHANGE_PCT,
                WidgetField.GAIN_ABS, WidgetField.GAIN_PCT, WidgetField.CHART,
            ),
            portfolio.fields,
        )

        val blocks = setOf(
            WidgetField.PRICE, WidgetField.CHANGE_PCT, WidgetField.OPEN, WidgetField.PREV_CLOSE, WidgetField.CHART,
        )
        assertEquals(blocks, WidgetConfig.create(4, WidgetKind.SINGLE).fields)
        assertEquals(blocks, WidgetConfig.create(5, WidgetKind.TWO).fields)
        assertEquals(
            blocks + setOf(WidgetField.TIMESTAMP, WidgetField.CHANGE_ABS),
            WidgetConfig.create(6, WidgetKind.CHART).fields,
        )
        assertEquals("single.default", WidgetConfig.create(4, WidgetKind.SINGLE).presetId)
        assertEquals("two.default", WidgetConfig.create(5, WidgetKind.TWO).presetId)
        assertEquals("chart.default", WidgetConfig.create(6, WidgetKind.CHART).presetId)
    }

    @Test
    fun createdKindsUseTheRightDefaultSources() {
        assertEquals(WidgetSource.Watchlist("default"), WidgetConfig.create(1, WidgetKind.LIST).source)
        assertEquals(WidgetSource.Portfolio, WidgetConfig.create(2, WidgetKind.PORTFOLIO).source)
        assertEquals(
            WidgetSource.Symbols(listOf("AAPL")),
            WidgetConfig.create(3, WidgetKind.SINGLE, WidgetSource.Symbols(listOf("AAPL"))).source,
        )
    }

    @Test
    fun remapMovesConfigsToNewIds() {
        val configs = mapOf(
            1 to WidgetConfig(appWidgetId = 1, kind = WidgetKind.SINGLE, source = WidgetSource.Symbols(listOf("AAPL"))),
            2 to WidgetConfig(appWidgetId = 2, kind = WidgetKind.STRIP, source = WidgetSource.Symbols(listOf("A", "B"))),
            3 to WidgetConfig(appWidgetId = 3, kind = WidgetKind.LIST, source = WidgetSource.Watchlist()),
        )
        val moved = remapWidgetConfigs(configs, intArrayOf(1, 2), intArrayOf(11, 22))
        assertEquals(setOf(3, 11, 22), moved.keys)
        assertEquals(11, moved.getValue(11).appWidgetId)
        assertEquals(WidgetSource.Symbols(listOf("A", "B")), moved.getValue(22).source)
        assertNull(moved[1])

        // A restore that gets no new id drops it instead of resurrecting the old one.
        val dropped = remapWidgetConfigs(configs, intArrayOf(1, 2), intArrayOf())
        assertEquals(setOf(3), dropped.keys)
    }

    @Test
    fun removingWidgetsRemovesTheirConfigs() {
        val configs = mapOf(
            1 to WidgetConfig(appWidgetId = 1, kind = WidgetKind.SINGLE, source = WidgetSource.Symbols(listOf("AAPL"))),
            2 to WidgetConfig(appWidgetId = 2, kind = WidgetKind.LIST, source = WidgetSource.Watchlist()),
            3 to WidgetConfig(appWidgetId = 3, kind = WidgetKind.CHART, source = WidgetSource.Symbols(listOf("MSFT"))),
        )
        assertEquals(setOf(2), removeWidgetConfigs(configs, listOf(1, 3)).keys)
        assertTrue(removeWidgetConfigs(emptyMap(), listOf(9)).isEmpty())
    }

    @Test
    fun malformedConfigDoesNotDropTheOthers() {
        val valid = JSONObject()
            .put("v", 1)
            .put("k", "SINGLE")
            .put("src", JSONObject().put("t", "symbols").put("l", JSONArray().put("AAPL")))
        val badSource = JSONObject().put("v", 1).put("k", "TWO").put("src", JSONObject().put("t", "nonsense"))
        val notAnObject = "garbage"
        val input = JSONObject().put("v", 1).put(
            "widgetConfigs",
            JSONObject().put("1", valid).put("2", badSource).put("3", valid).put("4", notAnObject),
        )
        val decoded = Codec.decodeUser(input.toString())
        assertEquals(setOf(1, 3), decoded.widgetConfigs.keys)
        assertEquals("AAPL", (decoded.widgetConfigs.getValue(3).source as WidgetSource.Symbols).symbols.single())
        // The unreadable object is not dropped: it is parked and written back unchanged.
        assertEquals(setOf(2), decoded.widgetConfigsRaw.keys)
        val written = JSONObject(Codec.encodeUser(decoded)).getJSONObject("widgetConfigs")
        assertEquals("nonsense", written.getJSONObject("2").getJSONObject("src").getString("t"))
        // A non-object value cannot be written back as an object and is left out.
        assertFalse(written.has("4"))
    }

    @Test
    fun appearanceValuesAreClampedOnDecode() {
        val input = JSONObject().put("v", 1).put(
            "widgetConfigs",
            JSONObject().put(
                "1",
                JSONObject()
                    .put("v", 1)
                    .put("k", "SINGLE")
                    .put("src", JSONObject().put("t", "portfolio"))
                    .put(
                        "a",
                        JSONObject().put("op", 250).put("r", -4).put("scale", 10.0).put("d", "TINY"),
                    ),
            ),
        )
        val appearance = Codec.decodeUser(input.toString()).widgetConfigs.getValue(1).appearance
        assertEquals(100, appearance.opacity)
        assertEquals(0, appearance.cornerRadiusDp)
        assertEquals(WidgetAppearance.MAX_TEXT_SCALE, appearance.textScale)
        assertEquals(WidgetDensity.COMFORTABLE, appearance.density)
    }

    @Test
    fun legacyKeysAreStillWrittenForDowngrades() {
        val user = UserData(
            widgets = mapOf(7 to listOf("AAPL")),
            widgetThemes = mapOf(7 to WidgetTheme.LIGHT),
            widgetConfigs = mapOf(
                7 to WidgetConfig(appWidgetId = 7, kind = WidgetKind.SINGLE, source = WidgetSource.Symbols(listOf("AAPL"))),
            ),
        )
        val encoded = JSONObject(Codec.encodeUser(user))
        assertEquals("LIGHT", encoded.getJSONObject("wthemes").getString("7"))
        assertEquals("AAPL", encoded.getJSONObject("widgets").getJSONArray("7").getString(0))
        assertTrue(encoded.has("widgetConfigs"))
    }

    @Test
    fun newerConfigVersionIsPreservedVerbatim() {
        val future = JSONObject()
            .put("v", WidgetConfig.CURRENT_VERSION + 1)
            .put("k", "SINGLE")
            .put("src", JSONObject().put("t", "symbols").put("l", JSONArray().put("AAPL")))
            .put("futureOnly", JSONObject().put("x", 1).put("y", "keep me"))
        val input = JSONObject().put("v", 1).put(
            "widgetConfigs",
            JSONObject()
                .put(
                    "8",
                    JSONObject().put("v", 1).put("k", "SINGLE")
                        .put("src", JSONObject().put("t", "symbols").put("l", JSONArray().put("MSFT"))),
                )
                .put("9", future),
        )
        val decoded = Codec.decodeUser(input.toString())
        assertEquals(setOf(8), decoded.widgetConfigs.keys)
        assertEquals("MSFT", (decoded.widgetConfigs.getValue(8).source as WidgetSource.Symbols).symbols.single())

        val raw = JSONObject(decoded.widgetConfigsRaw.getValue(9))
        assertEquals(WidgetConfig.CURRENT_VERSION + 1, raw.getInt("v"))
        assertEquals(1, raw.getJSONObject("futureOnly").getInt("x"))

        // Writing the file back keeps the newer entry as an object, with all its fields.
        val written = JSONObject(Codec.encodeUser(decoded)).getJSONObject("widgetConfigs")
        assertEquals(WidgetConfig.CURRENT_VERSION + 1, written.getJSONObject("9").getInt("v"))
        assertEquals("keep me", written.getJSONObject("9").getJSONObject("futureOnly").getString("y"))

        val again = Codec.decodeUser(Codec.encodeUser(decoded))
        assertEquals(decoded.widgetConfigs, again.widgetConfigs)
        val againRaw = JSONObject(again.widgetConfigsRaw.getValue(9))
        assertEquals(raw.getInt("v"), againRaw.getInt("v"))
        assertEquals("keep me", againRaw.getJSONObject("futureOnly").getString("y"))
    }

    @Test
    fun newlyPlacedWidgetGetsAConfigOnAnUpgradedInstall() {
        // A 1.1.2 user, already saved once by this build: configs exist for the old widget.
        val legacy = JSONObject()
            .put("v", 1)
            .put("widgets", JSONObject().put("42", JSONArray().put("AAPL")))
            .put("wthemes", JSONObject().put("42", "BLACK"))
        val saved = Codec.decodeUser(Codec.encodeUser(Codec.decodeUser(legacy.toString())))
        assertEquals(setOf(42), saved.widgetConfigs.keys)
        assertNull(saved.widgetConfigs[57])

        // The launcher then places a new single widget 57 and the setup screen saves it.
        val created = WidgetConfig.create(57, WidgetKind.SINGLE, WidgetSource.Symbols(listOf("MSFT")))
        val after = saved.withWidgetConfig(created.copy(appearance = created.appearance.copy(theme = WidgetTheme.DARK)))
        val config = after.widgetConfigs.getValue(57)
        assertEquals(WidgetKind.SINGLE, config.kind)
        assertEquals(WidgetSource.Symbols(listOf("MSFT")), config.source)
        assertEquals("single.default", config.presetId)
        assertEquals(WidgetPresets.forKind(WidgetKind.SINGLE)!!.fields, config.fields)
        assertEquals(WidgetTheme.DARK, config.appearance.theme)
        assertEquals(listOf("MSFT"), after.widgets[57])
        assertEquals(WidgetTheme.DARK, after.widgetThemes[57])
        // The old widget keeps its config, and the new one survives a save and reload.
        assertEquals(WidgetKind.LEGACY_UNKNOWN, after.widgetConfigs.getValue(42).kind)
        val reloaded = Codec.decodeUser(Codec.encodeUser(after))
        assertEquals(after.widgetConfigs, reloaded.widgetConfigs)
    }

    @Test
    fun presentConfigsAreMergedWithLegacyWidgets() {
        val future = JSONObject()
            .put("v", WidgetConfig.CURRENT_VERSION + 1)
            .put("k", "SINGLE")
            .put("src", JSONObject().put("t", "symbols").put("l", JSONArray().put("MSFT")))
        val input = JSONObject()
            .put("v", 1)
            .put("widgets", JSONObject().put("7", JSONArray().put("AAPL")))
            .put("wthemes", JSONObject().put("7", "BLACK"))
            .put("widgetConfigs", JSONObject().put("9", future))
        val decoded = Codec.decodeUser(input.toString())

        // 7 predates configs and is backfilled; 9 belongs to a newer app and stays raw.
        assertEquals(setOf(7), decoded.widgetConfigs.keys)
        assertEquals(WidgetSource.Symbols(listOf("AAPL")), decoded.widgetConfigs.getValue(7).source)
        assertEquals(WidgetTheme.BLACK, decoded.widgetConfigs.getValue(7).appearance.theme)
        assertEquals(setOf(9), decoded.widgetConfigsRaw.keys)
        assertEquals(listOf("AAPL"), decoded.widgets[7])
    }

    @Test
    fun undecodableConfigKeepsItsSettings() {
        val unknownSource = JSONObject()
            .put("v", 1)
            .put("k", "SINGLE")
            .put("src", JSONObject().put("t", "futureThing").put("x", 5))
            .put("a", JSONObject().put("theme", "BLACK"))
        val input = JSONObject().put("v", 1).put("widgetConfigs", JSONObject().put("7", unknownSource))
        val decoded = Codec.decodeUser(input.toString())
        assertTrue(decoded.widgetConfigs.isEmpty())
        assertEquals(setOf(7), decoded.widgetConfigsRaw.keys)

        val written = JSONObject(Codec.encodeUser(decoded)).getJSONObject("widgetConfigs").getJSONObject("7")
        assertEquals("BLACK", written.getJSONObject("a").getString("theme"))
        assertEquals("futureThing", written.getJSONObject("src").getString("t"))
        assertEquals(5, written.getJSONObject("src").getInt("x"))

        // Another load/save keeps it verbatim too.
        val again = JSONObject(Codec.encodeUser(Codec.decodeUser(Codec.encodeUser(decoded))))
            .getJSONObject("widgetConfigs").getJSONObject("7")
        assertEquals("BLACK", again.getJSONObject("a").getString("theme"))
        assertEquals("futureThing", again.getJSONObject("src").getString("t"))

        // A config with no source at all is likewise parked, not discarded.
        val noSource = JSONObject().put("v", 1).put("k", "SINGLE")
        val noSourceInput = JSONObject().put("v", 1).put("widgetConfigs", JSONObject().put("8", noSource))
        val noSourceDecoded = Codec.decodeUser(noSourceInput.toString())
        assertTrue(noSourceDecoded.widgetConfigs.isEmpty())
        assertEquals(setOf(8), noSourceDecoded.widgetConfigsRaw.keys)
    }

    @Test
    fun blankMoversCategoryFallsBackInsteadOfLosingTheConfig() {
        val blank = WidgetConfig(
            appWidgetId = 1,
            kind = WidgetKind.CHART,
            source = WidgetSource.Movers(""),
            presetId = "chart.default",
        )
        val decoded = Codec.decodeUser(Codec.encodeUser(UserData(widgetConfigs = mapOf(1 to blank))))
        val config = decoded.widgetConfigs.getValue(1)
        assertEquals(WidgetSource.Movers(WidgetSource.Movers.DEFAULT_CATEGORY), config.source)
        assertEquals("chart.default", config.presetId)
        assertTrue(decoded.widgetConfigsRaw.isEmpty())
    }

    @Test
    fun migratedConfigsGetTheirKindFromTheLauncher() {
        val legacy = JSONObject()
            .put("v", 1)
            .put("widgets", JSONObject().put("11", JSONArray().put("AAPL")))
            .put("wthemes", JSONObject().put("11", "BLACK").put("12", "LIGHT"))
        val decoded = Codec.decodeUser(legacy.toString())
        assertEquals(WidgetKind.LEGACY_UNKNOWN, decoded.widgetConfigs.getValue(11).kind)

        val upgraded = decoded.withResolvedWidgetKind(11, WidgetKind.SINGLE)
        val single = upgraded.widgetConfigs.getValue(11)
        assertEquals(WidgetKind.SINGLE, single.kind)
        assertEquals("single.default", single.presetId)
        assertEquals(WidgetPresets.forKind(WidgetKind.SINGLE)!!.fields, single.fields)
        assertTrue(single.appearance.showChart)
        assertEquals(WidgetTheme.BLACK, single.appearance.theme)
        assertEquals(WidgetSource.Symbols(listOf("AAPL")), single.source)

        // A theme-only id is a list widget: its empty placeholder list becomes the watchlist.
        val list = upgraded.withResolvedWidgetKind(12, WidgetKind.LIST).widgetConfigs.getValue(12)
        assertEquals(WidgetKind.LIST, list.kind)
        assertEquals(WidgetSource.Watchlist(), list.source)
        assertEquals("list.default", list.presetId)
        assertEquals(WidgetTheme.LIGHT, list.appearance.theme)

        // Resolving again, or with no kind, changes nothing.
        assertEquals(upgraded, upgraded.withResolvedWidgetKind(11, WidgetKind.TWO))
        assertEquals(upgraded, upgraded.withResolvedWidgetKind(11, WidgetKind.LEGACY_UNKNOWN))
        val reloaded = Codec.decodeUser(Codec.encodeUser(upgraded))
        assertEquals(upgraded.widgetConfigs, reloaded.widgetConfigs)
    }

    @Test
    fun configsFromANewerAppAreNeverRewritten() {
        val future = JSONObject()
            .put("v", WidgetConfig.CURRENT_VERSION + 1)
            .put("k", "SINGLE")
            .put("futureOnly", JSONObject().put("x", 1))
            .put("src", JSONObject().put("t", "symbols").put("l", JSONArray().put("AAPL")))
        val input = JSONObject()
            .put("v", 1)
            .put("widgets", JSONObject().put("5", JSONArray().put("AAPL")))
            .put("widgetConfigs", JSONObject().put("5", future))
        val decoded = Codec.decodeUser(input.toString())
        assertTrue(decoded.widgetConfigs.isEmpty())
        assertEquals(setOf(5), decoded.widgetConfigsRaw.keys)

        // Setup and kind resolution both leave it alone.
        val afterSetup = decoded.withWidgetConfig(
            WidgetConfig.create(5, WidgetKind.SINGLE, WidgetSource.Symbols(listOf("MSFT"))),
        )
        assertEquals(decoded, afterSetup)
        assertEquals(decoded, decoded.withResolvedWidgetKind(5, WidgetKind.SINGLE))

        val written = JSONObject(Codec.encodeUser(afterSetup)).getJSONObject("widgetConfigs").getJSONObject("5")
        assertEquals(WidgetConfig.CURRENT_VERSION + 1, written.getInt("v"))
        assertEquals(1, written.getJSONObject("futureOnly").getInt("x"))
        assertEquals("AAPL", written.getJSONObject("src").getJSONArray("l").getString(0))
    }
}
