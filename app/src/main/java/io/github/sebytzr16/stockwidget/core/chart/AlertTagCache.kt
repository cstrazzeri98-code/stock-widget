package io.github.sebytzr16.stockwidget.core.chart

/**
 * Keeps the measured text of the chart's alert tags across frames, keyed by alert, price and the
 * width the text is measured at. A drag changes the dragged alert's price only, so every other
 * tag is a cache hit and just one text is measured per frame.
 */
internal class AlertTagCache<T>(private val limit: Int = 64) {
    // Access order, so the least recently used entry is evicted first.
    private val entries = LinkedHashMap<String, T>(16, 0.75f, true)

    fun get(key: String, measure: () -> T): T {
        entries[key]?.let { return it }
        val value = measure()
        if (entries.size >= limit) entries.remove(entries.keys.first())
        entries[key] = value
        return value
    }

    /** The number of tags held; the tests use it to prove a repeat is not measured again. */
    val size: Int get() = entries.size
}
