package io.github.sebytzr16.stockwidget.core.heatmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TreemapTest {

    @Test
    fun tileAreasAreProportionalToTheirValues() {
        val tiles = Treemap.layout(listOf("A" to 4.0, "B" to 2.0, "C" to 1.0), 100.0, 100.0)
        assertEquals(3, tiles.size)
        val total = 4.0 + 2.0 + 1.0
        val expectedArea = 100.0 * 100.0 / total
        for (tile in tiles) {
            assertEquals(tile.value * expectedArea, tile.area, 1e-6)
        }
        assertEquals(100.0 * 100.0, tiles.sumOf { it.area }, 1e-6)
    }

    @Test
    fun tilesStayInsideTheBoundsWithoutOverlap() {
        val values = listOf("A" to 50.0, "B" to 25.0, "C" to 12.0, "D" to 6.0, "E" to 3.0, "F" to 1.5, "G" to 0.5)
        val tiles = Treemap.layout(values, 320.0, 180.0)
        assertEquals(values.size, tiles.size)
        for (tile in tiles) {
            assertTrue("x ${tile.x}", tile.x >= -1e-6)
            assertTrue("y ${tile.y}", tile.y >= -1e-6)
            assertTrue("right ${tile.x + tile.width}", tile.x + tile.width <= 320.0 + 1e-6)
            assertTrue("bottom ${tile.y + tile.height}", tile.y + tile.height <= 180.0 + 1e-6)
            assertTrue(tile.width >= -1e-9)
            assertTrue(tile.height >= -1e-9)
        }
        assertEquals(values.sumOf { it.second }, tiles.sumOf { it.value }, 1e-9)
    }

    @Test
    fun zeroAndInvalidWeightsAreIgnored() {
        val tiles = Treemap.layout(listOf("A" to 1.0, "B" to 0.0, "C" to Double.NaN, "D" to -2.0), 10.0, 10.0)
        assertEquals(listOf("A"), tiles.map { it.id })
        assertTrue(Treemap.layout(emptyList()).isEmpty())
    }

    @Test
    fun colorScaleUsesNeutralForNullAndDivergesForMoves() {
        val neutral = 0xFF808080.toInt()
        val up = 0xFF00A000.toInt()
        val down = 0xFFC00000.toInt()

        assertEquals(neutral, HeatColors.argb(null, neutral, up, down))
        assertEquals(neutral, HeatColors.argb(Double.NaN, neutral, up, down))
        assertEquals(0f, HeatColors.level(null), 0f)
        assertTrue(HeatColors.level(1.5) > 0f)
        assertTrue(HeatColors.level(-1.5) < 0f)

        val green = HeatColors.argb(2.0, neutral, up, down)
        val red = HeatColors.argb(-2.0, neutral, up, down)
        assertTrue(channel(green, 8) > channel(neutral, 8))
        assertTrue(channel(green, 16) < channel(neutral, 16))
        assertTrue(channel(red, 16) > channel(neutral, 16))
        assertTrue(channel(red, 8) < channel(neutral, 8))

        // A stronger move is further from neutral than a weaker one.
        val weak = HeatColors.argb(0.2, neutral, up, down)
        assertTrue(abs(green - neutral) > abs(weak - neutral))
    }

    @Test
    fun labelContrastsWithTheCellFill() {
        // Dark fills (a strong move in the light theme) get white text; light fills get black.
        assertEquals(0xFFFFFFFF.toInt(), HeatColors.labelColor(0xFF12783A.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), HeatColors.labelColor(0xFF1C1F1E.toInt()))
        assertEquals(0xFF000000.toInt(), HeatColors.labelColor(0xFF45C97A.toInt()))
        assertEquals(0xFF000000.toInt(), HeatColors.labelColor(0xFFF0F0EE.toInt()))
    }

    private fun channel(argb: Int, shift: Int): Int = argb ushr shift and 0xFF
}
