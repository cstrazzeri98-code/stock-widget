package io.github.sebytzr16.stockwidget.core.chart

import kotlin.math.abs

/**
 * Where the tags of the alert lines go on the price scale. A tag sits at its line when nothing
 * covers it, otherwise at the nearest free slot. Singles get first use of the scale. Dense
 * ladders keep every visible line but show a tag only where there is space to read and tap it;
 * a ladder that already shows a tag never shifts a second one.
 */
internal object AlertTagLayout {

    /** A tag already placed on the scale, in device pixels. */
    data class Box(val top: Float, val bottom: Float)

    /**
     * The two x ends of the leader that ties a tag moved off its line back to it, as
     * (lineX, tagX): it runs from (lineX, the line's y) to (tagX, the tag's centre). An inline tag
     * hangs at the plot's left over its own line, so the leader is a short vertical at its right
     * edge; a gutter tag is reached from the scale's right edge at the tag's left edge.
     */
    fun connector(inside: Boolean, scaleRight: Float, tagLeft: Float, tagRight: Float): Pair<Float, Float> =
        if (inside) tagRight to tagRight else scaleRight to tagLeft

    /**
     * The top of a tag [height] high whose line sits at [priceY], or null when a [ladder] rung
     * gets no tag. A rung that fits at its own line is always tagged, so a spread-out ladder can
     * show a tag near each of its lines.
     */
    fun tagTop(
        priceY: Float,
        height: Float,
        plotTop: Float,
        priceBottom: Float,
        gap: Float,
        placed: List<Box>,
        ladder: Boolean,
        ladderTagged: Boolean,
    ): Float? {
        val lastTop = (priceBottom - height).coerceAtLeast(plotTop)
        val ideal = (priceY - height / 2f).coerceIn(plotTop, lastTop)
        fun fits(top: Float): Boolean = top >= plotTop && top <= lastTop &&
            placed.none { top < it.bottom + gap && top + height + gap > it.top }
        return when {
            fits(ideal) -> ideal
            ladder && ladderTagged -> null
            else -> placed.asSequence().flatMap { sequenceOf(it.top - gap - height, it.bottom + gap) }
                .filter(::fits).minByOrNull { abs(it - ideal) } ?: ideal.takeUnless { ladder }
        }
    }
}
