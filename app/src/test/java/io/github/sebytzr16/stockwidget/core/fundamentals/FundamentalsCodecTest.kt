package io.github.sebytzr16.stockwidget.core.fundamentals

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.MarketData
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FundamentalsCodecTest {

    private val now = 1_800_000_000_000L

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/fundamentals/$name.json")).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun parsed(name: String, symbol: String): Fundamentals =
        requireNotNull(QuoteSummaryParser.parse(fixture(name), symbol, now))

    @Test
    fun equityAndFundSnapshotsRoundTripThroughMarketJson() {
        val values = mapOf(
            "AAPL" to parsed("aapl", "AAPL"),
            "SPY" to parsed("spy", "SPY"),
            "^GSPC" to parsed("gspc", "^GSPC"),
            "BTC-USD" to parsed("btc-usd", "BTC-USD"),
        )
        val input = MarketData(quotes = emptyMap(), fundamentals = values)
        val decoded = Codec.decodeMarket(Codec.encodeMarket(input))
        assertEquals(values, decoded.fundamentals)
    }

    @Test
    fun olderMarketFilesSimplyHaveNoFundamentals() {
        // Files written before the fundamentals cache existed must keep decoding.
        val legacy = """{"v":3,"quotes":{},"fx":{"USDEUR":0.92},"ok":5,"try":6,"movers":{}}"""
        assertTrue(Codec.decodeMarket(legacy).fundamentals.isEmpty())
        assertTrue(Codec.decodeMarket("""{"v":1}""").fundamentals.isEmpty())
    }

    @Test
    fun oneUnreadableEntryNeverDiscardsTheOthers() {
        val object0 = JSONObject(
            """{"AAPL":{"t":0},"MSFT":{"t":$now,"cur":"USD"},"BAD":"not an object","NULL":null}""",
        )
        val decoded = FundamentalsCodec.decodeAll(object0)
        assertEquals(setOf("MSFT"), decoded.keys)
        assertEquals(now, decoded.getValue("MSFT").fetchedAt)
        assertEquals("USD", decoded.getValue("MSFT").currency)
        assertNull(decoded.getValue("MSFT").stats)
        assertTrue(FundamentalsCodec.decodeAll(null).isEmpty())
    }

    @Test
    fun fieldsWrittenByANewerBuildAreIgnoredButTheRestStillDecodes() {
        // A downgrade keeps reading the known fields and never throws the whole cache away.
        val entry = JSONObject(
            """{"AAPL":{"t":$now,"cur":"USD","currencies":{"x":1},"futureSection":{"x":1},"st":{"cap":5.0,"newField":true}}}""",
        )
        val value = FundamentalsCodec.decodeAll(entry).getValue("AAPL")
        assertEquals("USD", value.currency)
        assertEquals(5.0, value.stats!!.marketCap!!, 0.0)
    }

    @Test
    fun theStatementCurrencySurvivesTheRoundTripAndOlderEntriesStillDecode() {
        val snapshot = parsed("aapl", "AAPL")
        assertEquals("USD", snapshot.financialCurrency)
        assertEquals(snapshot, FundamentalsCodec.decode("AAPL", FundamentalsCodec.encode(snapshot)))

        // A cache written before the field existed keeps decoding with no statement currency.
        val older = FundamentalsCodec.decodeAll(
            JSONObject("""{"AAPL":{"t":$now,"cur":"GBp","ty":"EQUITY"}}"""),
        ).getValue("AAPL")
        assertEquals("GBp", older.currency)
        assertEquals("", older.financialCurrency)
        // The statements were still reported in pounds, never in pence.
        assertEquals("GBP", older.statementCurrency)
    }

    @Test
    fun earningsSectionRoundTripsAndOlderEntriesDecodeWithoutIt() {
        val snapshot = parsed("aapl", "AAPL")
        assertEquals(snapshot, FundamentalsCodec.decode("AAPL", FundamentalsCodec.encode(snapshot)))

        // An entry cached before the earnings section existed simply carries none.
        val older = FundamentalsCodec.decodeAll(
            JSONObject("""{"AAPL":{"t":$now,"cur":"USD","ty":"EQUITY"}}"""),
        ).getValue("AAPL")
        assertNull(older.earnings)
    }

    @Test
    fun quarterCurrencyRoundTripsAndOlderQuartersDecodeWithoutIt() {
        val snapshot = Fundamentals(
            symbol = "X",
            fetchedAt = now,
            earnings = Fundamentals.Earnings(
                history = listOf(Fundamentals.Quarter("2025-09-30", 1.2, 1.1, 9.09, "GBP")),
            ),
        )
        assertEquals(snapshot, FundamentalsCodec.decode("X", FundamentalsCodec.encode(snapshot)))

        // A quarter written before the field existed simply has no currency of its own.
        val older = FundamentalsCodec.decodeAll(
            JSONObject("""{"X":{"t":$now,"ea":{"q":[{"l":"Q","a":1.0}]}}}"""),
        ).getValue("X").earnings!!.history.single()
        assertEquals("", older.currency)
    }

    @Test
    fun missingFieldsDecodeAsNullAndAreNotWrittenAsZero() {
        val snapshot = Fundamentals(symbol = "X", fetchedAt = now)
        val encoded = FundamentalsCodec.encode(snapshot)
        assertEquals(now, encoded.getLong("t"))
        assertEquals(1, encoded.length())
        assertNull(FundamentalsCodec.decode("X", encoded)!!.stats)
        assertEquals(snapshot, FundamentalsCodec.decode("X", encoded))
    }
}
