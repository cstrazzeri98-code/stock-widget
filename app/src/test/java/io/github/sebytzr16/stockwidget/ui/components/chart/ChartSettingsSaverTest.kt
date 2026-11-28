package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartSettingsSaverTest {

    @Test
    fun settingsSurviveARotation() {
        val settings = ChartSettings(
            mode = ChartMode.CANDLE,
            volume = true,
            averages = setOf(50, 20),
            extended = true,
        )
        val saved = with(ChartSettingsSaver) {
            val scope = object : SaverScope {
                override fun canBeSaved(value: Any): Boolean = true
            }
            scope.save(settings)
        }
        assertEquals(settings, ChartSettingsSaver.restore(saved!!))
    }

    @Test
    fun settingsSavedBeforeExtendedHoursStillRestore() {
        // An older saved list had three entries: mode, volume and the moving averages.
        val restored = ChartSettingsSaver.restore(listOf("CANDLE", "true", "20,50"))!!
        assertEquals(ChartMode.CANDLE, restored.mode)
        assertTrue(restored.volume)
        assertEquals(setOf(20, 50), restored.averages)
        // Without a saved choice, the chart shows the regular session only.
        assertFalse(restored.extended)
    }

    @Test
    fun theDefaultChartIsTheRegularSession() {
        val settings = ChartSettings()
        assertEquals(ChartMode.LINE, settings.mode)
        assertFalse(settings.volume)
        assertTrue(settings.averages.isEmpty())
        assertFalse(settings.extended)
    }
}
