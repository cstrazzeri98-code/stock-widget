package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicesTest {

    private val added = mapOf(
        "^GSPTSE" to "TSX",
        "000001.SS" to "Shanghai",
        "^BSESN" to "Sensex",
        "^NSEI" to "Nifty 50",
        "^AXJO" to "ASX 200",
    )

    @Test
    fun newIndicesAreInTheCatalog() {
        for ((symbol, short) in added) {
            val info = Indices.POPULAR.firstOrNull { it.symbol == symbol }
            assertTrue("$symbol missing from the catalog", info != null)
            assertEquals(short, info!!.short)
        }
    }

    @Test
    fun shortNamesComeFromTheCatalog() {
        assertEquals("TSX", Indices.short("^GSPTSE"))
        assertEquals("Shanghai", Indices.short("000001.SS"))
        assertEquals("Sensex", Indices.short("^BSESN"))
        assertEquals("Nifty 50", Indices.short("^NSEI"))
        assertEquals("ASX 200", Indices.short("^AXJO"))
        assertNull(Indices.short("TSLA"))
    }

    @Test
    fun keywordsFindThem() {
        assertEquals(listOf("^BSESN"), Indices.matches("sensex").map { it.symbol })
        assertEquals(listOf("^GSPTSE"), Indices.matches("tsx").map { it.symbol })
        assertEquals(listOf("^NSEI"), Indices.matches("nifty").map { it.symbol })
    }

    @Test
    fun catalogHasNoDuplicateSymbols() {
        val seen = mutableSetOf<String>()
        for (info in Indices.POPULAR) {
            assertTrue("duplicate symbol ${info.symbol}", seen.add(info.symbol))
        }
    }

    /** 000001.SS has no caret, so callers must not rely on "^" to spot an index. */
    @Test
    fun indicesDoNotNeedACaret() {
        assertTrue(Indices.isCatalogIndex("000001.SS"))
        assertTrue(Indices.isCatalogIndex("^AXJO"))
        assertTrue(Indices.isCatalogIndex("^GSPC"))
        assertTrue(Indices.isCatalogIndex("ftsemib.mi"))
        assertFalse(Indices.isCatalogIndex("BTC-USD"))
        assertFalse(Indices.isCatalogIndex("TSLA"))
    }

    /** A quote is an index when the catalog knows it, even with no caret and no type from the API. */
    @Test
    fun quotesWithoutACaretAreIndices() {
        assertTrue(Quote("000001.SS").isIndex)
        assertTrue(Quote("FTSEMIB.MI").isIndex)
        assertTrue(Quote("FTSEMIB.MI", type = "EQUITY").isIndex)
        assertTrue(Quote("^GSPC").isIndex)
        assertFalse(Quote("AAPL", type = "EQUITY").isIndex)
        assertFalse(Quote("BTC-USD", type = "CRYPTOCURRENCY").isIndex)
    }

    @Test
    fun sectorsAreTheElevenSpdrEtfsInOrder() {
        assertEquals(
            listOf("XLK", "XLF", "XLV", "XLY", "XLP", "XLE", "XLI", "XLU", "XLRE", "XLC", "XLB"),
            Sectors.SYMBOLS,
        )
        assertEquals(11, Sectors.ALL.size)
        assertEquals("xlk", Sectors.info("xlk")?.symbol?.lowercase())
        assertEquals(null, Sectors.label("AAPL"))
        assertTrue(Sectors.label("XLK") != null)
    }
}
