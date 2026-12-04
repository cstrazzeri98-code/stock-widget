package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CurrencyConversionTest {

    // USDEUR: one USD buys 0.92 EUR; GBPUSD: one GBP buys 1.27 USD; no direct GBPJPY pair.
    private val fx = mapOf("USDEUR" to 0.92, "GBPUSD" to 1.27, "JPYUSD" to 0.0067)

    @Test
    fun directPairUsesItsRate() {
        assertEquals(0.92, CurrencyConversion.rate(fx, "USD", "EUR")!!, 1e-12)
    }

    @Test
    fun inversePairIsOneOverTheRate() {
        assertEquals(1.0 / 0.92, CurrencyConversion.rate(fx, "EUR", "USD")!!, 1e-12)
    }

    @Test
    fun sameCurrencyIsOne() {
        assertEquals(1.0, CurrencyConversion.rate(fx, "usd", "USD")!!, 0.0)
    }

    @Test
    fun crossRateThroughUsdWhenNoDirectPairExists() {
        // GBP -> EUR = (1.27 USD per GBP) × (0.92 EUR per USD)
        assertEquals(1.27 * 0.92, CurrencyConversion.rate(fx, "GBP", "EUR")!!, 1e-12)
        // EUR -> GBP = the reciprocal of that cross.
        assertEquals(1.0 / (1.27 * 0.92), CurrencyConversion.rate(fx, "EUR", "GBP")!!, 1e-12)
        // JPY is quoted as JPYUSD, so JPY -> EUR crosses through USD too.
        assertEquals(0.0067 * 0.92, CurrencyConversion.rate(fx, "JPY", "EUR")!!, 1e-12)
    }

    @Test
    fun unavailableWhenRatesCannotReachTheCurrency() {
        assertNull(CurrencyConversion.rate(mapOf("USDEUR" to 0.92), "CHF", "EUR"))
        assertNull(CurrencyConversion.rate(mapOf("USDEUR" to 0.0), "USD", "EUR"))
    }

    @Test
    fun crossRateUsesANonUsdPivot() {
        // The repository quotes every pair against the home currency, so with a CAD home only
        // GBPCAD and EURCAD are cached. GBP -> EUR must still resolve through CAD.
        val cad = mapOf("GBPCAD" to 1.72, "EURCAD" to 1.47)
        assertEquals(1.72 / 1.47, CurrencyConversion.rate(cad, "GBP", "EUR")!!, 1e-12)
        assertEquals(1.47 / 1.72, CurrencyConversion.rate(cad, "EUR", "GBP")!!, 1e-12)
        // USD is not cached at all, yet both directions stay reachable through CAD.
        assertEquals(1.0 / 1.47, CurrencyConversion.rate(cad, "CAD", "EUR")!!, 1e-12)
    }

    @Test
    fun rateAtIsTheOldestLegOfThePath() {
        val fx = mapOf("USDEUR" to 0.92, "GBPUSD" to 1.27)
        val fxAt = mapOf("USDEUR" to 500L, "GBPUSD" to 200L)
        // GBP -> EUR crosses both legs, so the older GBPUSD timestamp is the honest one.
        assertEquals(200L, CurrencyConversion.rateAt(fxAt, fx, "GBP", "EUR"))
        assertEquals(500L, CurrencyConversion.rateAt(fxAt, fx, "USD", "EUR"))
        // A direct pair with no recorded time, and a legacy file without any, both report unknown.
        assertNull(CurrencyConversion.rateAt(mapOf("GBPUSD" to 200L), fx, "USD", "EUR"))
        assertNull(CurrencyConversion.rateAt(emptyMap(), fx, "GBP", "EUR"))
    }

    @Test
    fun convertUsesExactDecimalMath() {
        val amount = BigDecimal("100.00")
        val converted = CurrencyConversion.convert(amount, "USD", "EUR", fx)
        assertEquals(0, BigDecimal("92").compareTo(requireNotNull(converted)))
        assertNull(CurrencyConversion.convert(amount, "CHF", "EUR", fx))
    }

    @Test
    fun availableListsCurrenciesFromKeysAndHome() {
        val codes = CurrencyConversion.available(fx, "CHF")
        assertTrue("CHF" in codes)
        assertTrue("USD" in codes)
        assertTrue("EUR" in codes)
        assertTrue("GBP" in codes)
        assertTrue("JPY" in codes)
        assertEquals(codes.sorted(), codes)
    }
}
