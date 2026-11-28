package io.github.sebytzr16.stockwidget.core.portfolio

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PrivacyTest {

    @Test
    fun maskedMoneyHidesBalancesButKeepsPricesAndDashes() {
        val locale = Locale.US
        assertEquals(Privacy.MASK, Privacy.money(1234.5, "USD", enabled = true, locale = locale))
        assertEquals(Fmt.money(1234.5, "USD", locale = locale), Privacy.money(1234.5, "USD", enabled = false, locale = locale))
        assertEquals(Privacy.MASK, Privacy.percent(12.34, enabled = true, locale = locale))
        assertEquals(Fmt.UNAVAILABLE, Privacy.masked(true, Fmt.UNAVAILABLE))
        assertEquals("•••", Privacy.MASK)
    }

    @Test
    fun settingsFromBeforeThePrivacyToggleDecodeUnmasked() {
        val json = JSONObject(Codec.encodeUser(UserData(settings = Settings(homeCurrency = "USD", privacyMask = true))))
        assertTrue(Codec.decodeUser(json.toString()).settings.privacyMask)

        json.getJSONObject("settings").remove("privacyMask")
        val old = Codec.decodeUser(json.toString())
        assertFalse(old.settings.privacyMask)
        assertEquals("USD", old.settings.homeCurrency)
    }

    @Test
    fun maskingAFormattedChangeKeepsItsDash() {
        val locale = Locale.US
        val unavailable = Fmt.amountAndPercent(Fmt.money(null, "USD", locale = locale), null)
        assertEquals(Fmt.UNAVAILABLE, Privacy.masked(true, unavailable))
        // A position's Today keeps the stock's own percentage while the money part is hidden.
        val visiblePercent = Fmt.amountAndPercent(Privacy.money(2.5, "USD", enabled = true, locale = locale), 1.2)
        assertEquals("${Privacy.MASK} (${Fmt.percent(1.2, locale = locale)})", visiblePercent)
    }
}
