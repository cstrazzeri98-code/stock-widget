package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.chart.CandleColors
import io.github.sebytzr16.stockwidget.core.chart.ChartGrid
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle
import io.github.sebytzr16.stockwidget.core.widget.WidgetAppearance
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CodecTest {

    private val user = UserData(
        items = listOf(WatchItem("AAPL", "Apple Inc.", pinned = true), WatchItem("^GSPC", "S&P 500")),
        holdings = mapOf("AAPL" to Holding(10.0, 197.3)),
        alerts = listOf(PriceAlert(7, "AAPL", AlertKind.MOVE, 3.0, enabled = true, lastFiredDay = "2026-10-26")),
        notes = mapOf("AAPL" to "Earnings soon\nTarget 240"),
        widgets = mapOf(42 to listOf("AAPL", "MSFT")),
        settings = Settings(
            theme = ThemeMode.DARK, pureBlack = true, dynamicColor = true, refreshMinutes = 60,
            onlyWhenOpen = false, extendedHours = false, alertsEnabled = false, homeCurrency = "EUR",
            sort = SortMode.CHANGE, indices = listOf("^FTSE"),
        ),
        widgetThemes = mapOf(42 to WidgetTheme.BLACK, 43 to WidgetTheme.LIGHT),
        // What a pre-config file with the maps above loads as; the codec backfills these.
        widgetConfigs = mapOf(
            42 to WidgetConfig(
                appWidgetId = 42,
                kind = WidgetKind.LEGACY_UNKNOWN,
                source = WidgetSource.Symbols(listOf("AAPL", "MSFT")),
                appearance = WidgetAppearance(theme = WidgetTheme.BLACK, showChart = false),
            ),
            43 to WidgetConfig(
                appWidgetId = 43,
                kind = WidgetKind.LEGACY_UNKNOWN,
                source = WidgetSource.Symbols(emptyList()),
                appearance = WidgetAppearance(theme = WidgetTheme.LIGHT, showChart = false),
            ),
        ),
    )

    private val market = MarketData(
        quotes = mapOf(
            "AAPL" to Quote(
                symbol = "AAPL", name = "Apple Inc.", price = 227.48, previousClose = 224.69, open = 225.1,
                dayHigh = 228.95, dayLow = 223.8, volume = 48_200_000, yearHigh = 237.23, yearLow = 164.08,
                currency = "USD", exchange = "NASDAQ", type = "EQUITY", priceHint = 2, marketTime = 5L,
                fetchedAt = 6L, gmtOffsetSec = -14400, pre = Session(1, 2), regular = Session(2, 3),
                post = Session(3, 4), extPrice = 228.1, extTime = 9L,
                intraday = listOf(PricePoint(10, 225.1), PricePoint(20, 227.48)),
            )
        ),
        fx = mapOf("USDEUR" to 0.92),
        fxAt = mapOf("USDEUR" to 99L),
        lastSuccess = 100L,
        lastAttempt = 101L,
        lastError = null,
    )

    @Test
    fun userRoundTrip() = assertEquals(user, Codec.decodeUser(Codec.encodeUser(user)))

    @Test
    fun portfolioPreferencesRoundTripAndOlderFilesGetDefaults() {
        val legacy = Codec.decodeUser("""{"v":1,"holdings":{"AAPL":{"q":10,"c":197.3}}}""")
        assertEquals(null, legacy.portfolioBenchmark)
        assertTrue(legacy.portfolioTargets.isEmpty())
        assertTrue(legacy.dripSymbols.isEmpty())
        assertEquals(10.0, legacy.holdings.getValue("AAPL").shares, 0.0)

        val updated = user.copy(
            portfolioBenchmark = "^GSPTSE",
            portfolioTargets = mapOf("AAPL" to "67.125".toBigDecimal(), "MSFT" to "0".toBigDecimal()),
            dripSymbols = setOf("AAPL"),
        )
        assertEquals(updated, Codec.decodeUser(Codec.encodeUser(updated)))
        val mixed = Codec.decodeUser("""{"portfolioBenchmark":"", "portfolioTargets":{"A":20,"B":"101","C":"bad"}}""")
        assertEquals(null, mixed.portfolioBenchmark)
        assertEquals(mapOf("A" to "20".toBigDecimal()), mixed.portfolioTargets)
    }

    @Test
    fun privacySettingsPersistIndependently() {
        val dir = Files.createTempDirectory("privacy-settings").toFile()
        try {
            val store = FileStore(dir)
            for (locked in listOf(false, true)) {
                for (hidden in listOf(false, true)) {
                    val updated = user.copy(settings = user.settings.copy(appLockEnabled = locked, hideAppContent = hidden))
                    assertTrue(store.saveUser(updated).isEmpty())
                    assertEquals(updated, FileStore(dir).loadUser())
                }
            }
        } finally {
            File(dir, "user.json").delete()
            dir.delete()
        }
    }

    @Test
    fun olderSettingsHaveAppLockAndScreenPrivacyOff() {
        val settings = Codec.decodeUser("""{"v":1,"settings":{"privacyMask":true}}""").settings
        assertTrue(settings.privacyMask)
        assertFalse(settings.appLockEnabled)
        assertFalse(settings.hideAppContent)
    }

    @Test
    fun userFileBeforeChartStylesKeepsSettingsAndWatchlist() {
        val legacy = Codec.decodeUser(
            """{"v":1,"items":[{"s":"AAPL","n":"Apple"}],"settings":{"theme":"DARK","home":"EUR"}}""",
        )
        assertEquals(listOf("AAPL"), legacy.items.map { it.symbol })
        assertEquals(ThemeMode.DARK, legacy.settings.theme)
        assertEquals("EUR", legacy.settings.homeCurrency)
        assertEquals(ChartStyle(), legacy.settings.chartStyle)
    }

    @Test
    fun chartStyleBeforeTechnicalsKeepsCustomAppearanceAndDefaultsNewOptions() {
        val legacy = Codec.decodeUser(
            """{"v":1,"settings":{"chartStyle":{"grid":"HORIZONTAL","hollowUp":true,"lastPriceLine":false}}}""",
        )
        assertEquals(
            ChartStyle(grid = ChartGrid.HORIZONTAL, hollowUp = true, lastPriceLine = false),
            legacy.settings.chartStyle,
        )
    }

    @Test
    fun customChartStyleRoundTrips() {
        val style = ChartStyle(
            body = ChartStyle.HIGH_CONTRAST,
            border = ChartStyle.MONO,
            wick = CandleColors(0xFFABCDEF.toInt(), 0xFF555555.toInt()),
            hollowUp = true,
            background = 0xFF010203.toInt(),
            crosshair = 0xFF040506.toInt(),
            grid = ChartGrid.HORIZONTAL,
            lastPriceLine = false,
            lastPriceLabel = false,
            bollinger = true,
            rsi = true,
            macd = true,
            logarithmic = true,
            adjustedPrices = true,
        )
        val customized = user.copy(settings = user.settings.copy(chartStyle = style))
        assertEquals(customized, Codec.decodeUser(Codec.encodeUser(customized)))
    }

    @Test
    fun marketRoundTrip() = assertEquals(market, Codec.decodeMarket(Codec.encodeMarket(market)))

    @Test
    fun shortNameRoundTripsAndDefaultsToNullInOlderMarketFiles() {
        val quote = Quote("TEST", name = "Example Industrial Holdings Inc.", shortName = "Example Engines")
        val market = MarketData(quotes = mapOf(quote.symbol to quote))
        assertEquals(market, Codec.decodeMarket(Codec.encodeMarket(market)))

        val fixture = javaClass.getResource("/market-1.1.2.json")!!.readText()
        assertEquals(null, Codec.decodeMarket(fixture).quotes.getValue("TEST").shortName)
    }

    /** Per-pair FX times are new: a market.json written before them must still load, with none. */
    @Test
    fun marketFileWithoutFxTimesLoadsWithNoRateTimes() {
        val legacy = Codec.decodeMarket("""{"v":4,"quotes":{},"fx":{"USDEUR":0.92},"ok":5}""")
        assertEquals(mapOf("USDEUR" to 0.92), legacy.fx)
        assertTrue(legacy.fxAt.isEmpty())
        val encoded = Codec.encodeMarket(MarketData(fx = mapOf("USDEUR" to 0.92), fxAt = mapOf("USDEUR" to 99L)))
        assertEquals(mapOf("USDEUR" to 99L), Codec.decodeMarket(encoded).fxAt)
    }

    @Test
    fun legacyZerosDecodeAsUnknownAndMalformedQuotesAreSkipped() {
        val fixture = javaClass.getResource("/market-1.1.2.json")!!.readText()
        val decoded = Codec.decodeMarket(fixture)
        assertEquals(setOf("TEST", "FULL"), decoded.quotes.keys)
        assertEquals(Quote("TEST", name = "Test stock", price = 12.5, currency = "USD"), decoded.quotes["TEST"])
        assertEquals(51L, decoded.quotes.getValue("FULL").volume!!)
        assertEquals(0.92, decoded.fx.getValue("USDEUR"), 0.0)
        assertEquals(100L, decoded.lastSuccess)
    }

    @Test
    fun nullableQuoteFieldsAreOmittedAndRoundTrip() {
        val input = MarketData(quotes = mapOf(
            "TEST" to Quote("TEST"),
            "HALT" to Quote("HALT", price = 12.5, volume = 0L),
        ))
        val encoded = Codec.encodeMarket(input)
        val quote = JSONObject(encoded).getJSONObject("quotes").getJSONObject("TEST")
        listOf("p", "pc", "o", "h", "l", "vol", "yh", "yl").forEach { assertFalse(quote.has(it)) }
        val decoded = Codec.decodeMarket(encoded)
        assertEquals(input, decoded)
        assertEquals(0L, decoded.quotes.getValue("HALT").volume!!)
    }

    @Test
    fun missingTickerSettingsUseDefaults() {
        val decoded = Codec.decodeUser("""{"settings":{"theme":"DARK"}}""")
        assertEquals(Settings.DEFAULT_INDICES, decoded.settings.indices)
        assertFalse(decoded.settings.indexTickerEnabled)
        assertEquals(IndexTickerSpeed.SLOW, decoded.settings.indexTickerSpeed)
    }

    @Test
    fun indicesRoundTrip() {
        val settings = Settings(indices = listOf("GC=F", "BTC-USD", "^FTSE"))
        val decoded = Codec.decodeUser(Codec.encodeUser(UserData(settings = settings)))
        assertEquals(settings, decoded.settings)
    }

    @Test
    fun autoBackupSettingsRoundTrip() {
        val settings = Settings(
            autoBackup = AutoBackupFrequency.WEEKLY,
            autoBackupFolder = "content://com.android.externalstorage.documents/tree/primary%3ABackups",
            autoBackupLastAt = 1_700_000_000_000L,
            autoBackupLastOk = true,
            autoBackupLastName = "stock-widget-backup-20261203.json",
        )
        val decoded = Codec.decodeUser(Codec.encodeUser(UserData(settings = settings)))
        assertEquals(settings.autoBackup, decoded.settings.autoBackup)
        assertEquals(settings.autoBackupFolder, decoded.settings.autoBackupFolder)
        assertEquals(settings.autoBackupLastAt, decoded.settings.autoBackupLastAt)
        assertEquals(settings.autoBackupLastOk, decoded.settings.autoBackupLastOk)
        assertEquals(settings.autoBackupLastName, decoded.settings.autoBackupLastName)
    }

    /** Files written before auto-backup existed must still load with the feature off. */
    @Test
    fun settingsWithoutAutoBackupDecodeAsOff() {
        val decoded = Codec.decodeUser("""{"v":1,"settings":{"theme":"DARK","home":"EUR"}}""")
        assertEquals(AutoBackupFrequency.OFF, decoded.settings.autoBackup)
        assertEquals("", decoded.settings.autoBackupFolder)
        assertEquals(0L, decoded.settings.autoBackupLastAt)
        assertFalse(decoded.settings.autoBackupLastOk)
    }

    @Test
    fun legacyIndexListKeepsEveryDistinctSymbolInOrder() {
        val symbols = (1..12).map { "^T$it" }
        val entries = (symbols + symbols.first()).joinToString(",") { "\"$it\"" }
        val decoded = Codec.decodeUser("""{"settings":{"indices":[$entries]}}""")
        assertEquals(symbols, decoded.settings.indices)
        assertEquals(symbols, Codec.decodeUser(Codec.encodeUser(decoded)).settings.indices)
    }

    @Test
    fun legacyTickerSettingsRoundTrip() {
        for (speed in IndexTickerSpeed.entries) {
            for (enabled in listOf(false, true)) {
                val decoded = Codec.decodeUser(
                    """{"settings":{"ticker":$enabled,"tickerSpeed":"${speed.name}","indices":["^GSPC"]}}""",
                )
                assertEquals(listOf("^GSPC"), decoded.settings.indices)
                assertEquals(enabled, decoded.settings.indexTickerEnabled)
                assertEquals(speed, decoded.settings.indexTickerSpeed)
                assertEquals(decoded.settings, Codec.decodeUser(Codec.encodeUser(decoded)).settings)
            }
        }
    }

    @Test
    fun unknownTickerSpeedFallsBackWithoutDroppingTheIndexSelection() {
        val decoded = Codec.decodeUser("""{"settings":{"tickerSpeed":"WARP","indices":["^GSPC"]}}""")
        assertEquals(IndexTickerSpeed.SLOW, decoded.settings.indexTickerSpeed)
        assertEquals(listOf("^GSPC"), decoded.settings.indices)
    }

    @Test
    fun moversRoundTripWithUnknownsNull() {
        val snapshot = MoversSnapshot(
            region = MoverRegion.US,
            category = MoverCategory.GAINERS,
            items = listOf(
                Mover("AAPL", "Apple Inc.", 227.48, 1.24, 48_200_000L, MoverCategory.GAINERS),
                Mover("XYZ", null, null, null, null, MoverCategory.GAINERS),
            ),
            fetchedAt = 123L,
            universeLabel = "United States",
        )
        val input = MarketData(movers = mapOf(moversKey(MoverRegion.US, MoverCategory.GAINERS) to snapshot))
        assertEquals(input, Codec.decodeMarket(Codec.encodeMarket(input)))
    }

    @Test
    fun legacyMarketAndSettingsGetMoversDefaults() {
        val fixture = javaClass.getResource("/market-1.1.2.json")!!.readText()
        assertTrue(Codec.decodeMarket(fixture).movers.isEmpty())
        val defaults = Codec.decodeUser("""{"items":[]}""").settings
        assertTrue(defaults.moversEnabled)
        assertEquals(MoverRegion.US, defaults.moversRegion)
        assertEquals(Settings.DEFAULT_MOVERS_CATEGORIES, defaults.moversCategories)
        // A screener category comes first, so a new user never opens on symbol-only trending.
        assertEquals(MoverCategory.GAINERS, defaults.moversCategories.first())
    }

    @Test
    fun customMoversSettingsRoundTrip() {
        val settings = Settings(
            moversEnabled = false,
            moversRegion = MoverRegion.US,
            moversCategories = listOf(MoverCategory.TRENDING, MoverCategory.MOST_ACTIVE),
        )
        val user = UserData(settings = settings)
        assertEquals(settings, Codec.decodeUser(Codec.encodeUser(user)).settings)
        val explicitlyEmpty = UserData(settings = Settings(moversCategories = emptyList()))
        assertTrue(Codec.decodeUser(Codec.encodeUser(explicitlyEmpty)).settings.moversCategories.isEmpty())
    }

    @Test
    fun unknownMoversValuesFallBackInsteadOfSilencingTheStrip() {
        val downgraded = Codec.decodeUser(
            """{"items":[],"settings":{"moversRegion":"CA","moversCategories":["GONE","ALSO_GONE"]}}"""
        ).settings
        assertEquals(MoverRegion.US, downgraded.moversRegion)
        assertEquals(Settings.DEFAULT_MOVERS_CATEGORIES, downgraded.moversCategories)
    }

    @Test
    fun watchColumnRoundTripsAndOlderFilesDefaultToDayChange() {
        // Files written before the setting existed show the original day change.
        assertEquals(WatchColumn.DAY_CHANGE, Codec.decodeUser("""{"items":[]}""").settings.watchColumn)
        assertEquals(WatchColumn.DAY_CHANGE, Codec.decodeUser("""{"settings":{"theme":"DARK"}}""").settings.watchColumn)
        // An unknown value (a downgrade) falls back instead of failing the whole file.
        assertEquals(WatchColumn.DAY_CHANGE, Codec.decodeUser("""{"settings":{"watchColumn":"GONE"}}""").settings.watchColumn)
        // Every choice survives a save and load.
        WatchColumn.entries.forEach { column ->
            val settings = Settings(watchColumn = column)
            val decoded = Codec.decodeUser(Codec.encodeUser(UserData(settings = settings))).settings
            assertEquals(column, decoded.watchColumn)
        }
    }

    @Test
    fun refreshIntervalFromOlderAndNewerFilesDecodes() {
        fun every(json: String) = Codec.decodeUser(json).settings.refreshMinutes
        // Values written by older builds keep their meaning.
        assertEquals(15, every("""{"settings":{"every":15}}"""))
        assertEquals(30, every("""{"settings":{"every":30}}"""))
        assertEquals(60, every("""{"settings":{"every":60}}"""))
        // The new Live and five-minute values survive a save and load.
        assertEquals(0, every("""{"settings":{"every":0}}"""))
        assertEquals(5, every("""{"settings":{"every":5}}"""))
        assertEquals(0, Codec.decodeUser(Codec.encodeUser(UserData(settings = Settings(refreshMinutes = 0)))).settings.refreshMinutes)
        assertEquals(5, Codec.decodeUser(Codec.encodeUser(UserData(settings = Settings(refreshMinutes = 5)))).settings.refreshMinutes)
        // A missing interval keeps the default; an unknown one snaps to a choice in the UI.
        assertEquals(30, every("""{"settings":{}}"""))
        assertEquals(15, every("""{"settings":{"every":20}}"""))
    }

    @Test
    fun dripSymbolsRoundTripAndAreOptionalInOlderFiles() {
        val withDrip = UserData(dripSymbols = setOf("KO", "MSFT"))
        assertEquals(withDrip, Codec.decodeUser(Codec.encodeUser(withDrip)))
        // A file written before DRIP existed has no "drip" key and loads with none enabled.
        val legacy = Codec.decodeUser("""{"v":1,"items":[{"s":"AAPL","n":"Apple"}]}""")
        assertTrue(legacy.dripSymbols.isEmpty())
    }

    @Test
    fun brokenFilesFallBackToEmpty() {
        val dir = Files.createTempDirectory("store").toFile()
        File(dir, "user.json").writeText("{not json")
        val store = FileStore(dir)
        assertEquals(UserData(), store.loadUser())
        store.saveUser(user)
        assertEquals(user, FileStore(dir).loadUser())
        dir.deleteRecursively()
    }
}
