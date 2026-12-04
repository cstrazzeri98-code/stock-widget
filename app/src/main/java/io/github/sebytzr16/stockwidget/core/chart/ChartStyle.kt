package io.github.sebytzr16.stockwidget.core.chart

enum class ChartGrid { NONE, HORIZONTAL, BOTH }

data class CandleColors(val up: Int, val down: Int)

data class ChartStyle(
    val body: CandleColors = CLASSIC,
    val border: CandleColors = CLASSIC,
    val wick: CandleColors = CLASSIC,
    val hollowUp: Boolean = false,
    val background: Int? = null,
    val grid: ChartGrid = ChartGrid.BOTH,
    val crosshair: Int? = null,
    val lastPriceLine: Boolean = true,
    val lastPriceLabel: Boolean = true,
    val bollinger: Boolean = false,
    val rsi: Boolean = false,
    val macd: Boolean = false,
    val logarithmic: Boolean = false,
    val adjustedPrices: Boolean = false,
) {
    companion object {
        val CLASSIC = CandleColors(0xFF16A466.toInt(), 0xFFE34C55.toInt())
        val MONO = CandleColors(0xFF999999.toInt(), 0xFF505050.toInt())
        val HIGH_CONTRAST = CandleColors(0xFF2787FF.toInt(), 0xFFFF9900.toInt())
    }
}
