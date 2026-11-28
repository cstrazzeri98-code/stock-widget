package io.github.sebytzr16.stockwidget.core.fundamentals

import io.github.sebytzr16.stockwidget.core.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/**
 * The card formatting rules, which are pure so they can be checked here: a loss keeps its sign,
 * and a total reported in the statement currency is never divided by a minor-unit factor.
 */
class FundamentalsFormatTest {

    private val us = Locale.US

    @Test
    fun statementTotalsAreNotRescaledForAMinorUnitQuote() {
        // A London listing quotes the price in pence and reports the statements in pounds:
        // "GBP" keeps the total, while the same number passed as "GBp" would shrink 100×.
        assertEquals("$3.2T", compactMoney(3_210_000_000_000.0, "USD", us))
        assertEquals("£4.1B", compactMoney(4_090_000_000.0, "GBP", us))
        assertEquals("£40.9M", compactMoney(4_090_000_000.0, "GBp", us))
        assertEquals(Fmt.UNAVAILABLE, compactMoney(null, "USD", us))
    }

    @Test
    fun majorMoneyConvertsAMinorUnitQuoteBeforeFormatting() {
        assertEquals("£1,234.50", majorMoney(123_450.0, "GBp", us))
        assertEquals("£1,234.50", majorMoney(1234.5, "GBP", us))
        assertEquals(Fmt.UNAVAILABLE, majorMoney(null, "GBp", us))
    }

    @Test
    fun quoteAmountsUseTheMajorUnitOfTheQuoteCurrency() {
        // Market values, EPS and targets follow the currency the instrument trades in, even when
        // the statements are reported in another one (a foreign issuer on a US exchange).
        assertEquals("GBP", majorCurrency("GBp"))
        assertEquals("USD", majorCurrency("USD"))
        assertEquals("", majorCurrency(""))
        assertEquals("$2.1T", compactMoney(2_100_000_000_000.0, majorCurrency("USD"), us))
        assertEquals("£4.1B", compactMoney(4_090_000_000.0, majorCurrency("GBp"), us))
    }

    @Test
    fun marginsAndWeightsKeepTheirMinusButGainsGetNoPlus() {
        assertEquals("46.21%", fractionPercent(0.4621, us))
        assertEquals("−3.50%", fractionPercent(-0.035, us))
        assertEquals("0.52%", fractionPercent(0.0052, us))
        assertEquals(Fmt.UNAVAILABLE, fractionPercent(null, us))
    }

    @Test
    fun growthIsAlwaysSigned() {
        assertEquals("+6.10%", growthPercent(0.061, us))
        assertEquals("−3.50%", growthPercent(-0.035, us))
        assertEquals(Fmt.UNAVAILABLE, growthPercent(null, us))
    }

    @Test
    fun perShareAmountsKeepTheQuoteUnit() {
        assertEquals("70.42p", perShare(70.42, "GBp", us))
        assertEquals("£4.50", perShare(4.5, "GBP", us))
        assertEquals(Fmt.UNAVAILABLE, perShare(null, "USD", us))
    }

    @Test
    fun compactCountsUseTheLocaleSeparators() {
        assertEquals("15.3B", compactCount(15_300_000_000L, us))
        assertEquals(Fmt.UNAVAILABLE, compactCount(null, us))
    }

    @Test
    fun the52WeekRangeIsAlwaysLowFirst() {
        // The card used to print the high first, so a real range read "$360.83 – $243.42".
        assertEquals("$243.42 – $360.83", rangeText(243.42, 360.83, "USD", us))
        assertEquals("$243.42 – $360.83", rangeText(360.83, 243.42, "USD", us))
        // One known end still shows, and both missing is a dash rather than a fake zero range.
        assertEquals("$360.83", rangeText(null, 360.83, "USD", us))
        assertEquals("$243.42", rangeText(243.42, null, "USD", us))
        assertNull(rangeText(null, null, "USD", us))
    }
}
