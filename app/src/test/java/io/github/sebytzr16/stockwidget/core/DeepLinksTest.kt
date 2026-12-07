package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinksTest {

    @Test
    fun acceptsOrdinaryTickers() {
        listOf("AAPL", "BRK-B", "BRK.B", "^GSPC", "BTC-USD", "A=B", "a1").forEach {
            assertTrue(it, DeepLinks.isValidSymbol(it))
        }
    }

    @Test
    fun rejectsAnythingThatIsNotAPlainSymbol() {
        listOf("", "AAPL/US", "AAPL MSFT", "AAPL\n", "%5EGSPC", "A".repeat(21), "A".repeat(20) + "B").forEach {
            assertFalse(it, DeepLinks.isValidSymbol(it))
        }
    }

    @Test
    fun acceptsSymbolsAtTheLengthLimit() {
        assertTrue(DeepLinks.isValidSymbol("A".repeat(20)))
    }

    @Test
    fun onlyTheSymbolHostCounts() {
        assertTrue(DeepLinks.isSymbolLink("stockwidget", "symbol"))
        assertTrue(DeepLinks.isSymbolLink("STOCKWIDGET", "SYMBOL"))
        assertFalse(DeepLinks.isSymbolLink("https", "symbol"))
        assertFalse(DeepLinks.isSymbolLink("stockwidget", "search"))
        assertFalse(DeepLinks.isSymbolLink(null, null))
    }

    @Test
    fun theLinkTargetMatchesTheManifestFilter() {
        assertEquals("stockwidget", DeepLinks.SCHEME)
        assertEquals("symbol", DeepLinks.HOST)
    }
}
