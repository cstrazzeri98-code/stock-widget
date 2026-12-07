package io.github.sebytzr16.stockwidget.core

/**
 * Background refresh intervals, persisted as [Settings.refreshMinutes]. Older builds wrote only
 * 15, 30 or 60, which keep their meaning; [LIVE] is stored as 0 and the five-minute chain as 5.
 */
object RefreshSchedule {

    /** Refreshes the visible screen every [LIVE_INTERVAL_MS] and falls back to the 5-min chain. */
    const val LIVE = 0
    const val FIVE_MINUTES = 5
    const val FIFTEEN_MINUTES = 15
    const val THIRTY_MINUTES = 30
    const val SIXTY_MINUTES = 60

    /** How often the open app refreshes while the setting is [LIVE]. */
    const val LIVE_INTERVAL_MS = 15_000L

    /** WorkManager's minimum periodic interval. */
    const val MIN_PERIODIC_MINUTES = 15

    /** Delay before the next run of the self-rescheduling 5-minute chain. */
    const val CHAIN_MINUTES = 5L

    /** Extra minutes a chain run may take (or be retried) before its quotes count as stale. */
    const val CHAIN_GRACE_MINUTES = 3

    val CHOICES = listOf(LIVE, FIVE_MINUTES, FIFTEEN_MINUTES, THIRTY_MINUTES, SIXTY_MINUTES)

    /** How a stored interval is scheduled in the background. */
    enum class Mode {
        /** The open app also refreshes every few seconds; the 5-min chain runs in the background. */
        LIVE,

        /** A self-rescheduling one-off every five minutes, because periodic work is 15 min minimum. */
        CHAIN,

        /** A single periodic WorkManager job of [FIFTEEN_MINUTES] or more. */
        PERIODIC,
    }

    fun mode(minutes: Int): Mode = when {
        minutes <= LIVE -> Mode.LIVE
        minutes <= FIVE_MINUTES -> Mode.CHAIN
        else -> Mode.PERIODIC
    }

    /** True when the five-minute chain should be kept running. */
    fun usesChain(minutes: Int): Boolean = mode(minutes) != Mode.PERIODIC

    internal enum class Completion { RETRY, CONTINUE_CHAIN, DONE }

    internal fun completion(failed: Boolean, attempt: Int, chain: Boolean, minutes: Int): Completion =
        when {
            failed && attempt < 2 -> Completion.RETRY
            chain && usesChain(minutes) -> Completion.CONTINUE_CHAIN
            else -> Completion.DONE
        }

    /** The WorkManager period for a periodic setting; five minutes is below its minimum. */
    fun periodicMinutes(minutes: Int): Int = minutes.coerceAtLeast(MIN_PERIODIC_MINUTES)

    /**
     * How old a quote may be before it counts as stale. Live and five-minute both run on the
     * five-minute chain, which can start late or be retried, so its period gets a grace window
     * instead of the bare period: without it quotes would flap to STALE between two runs.
     */
    fun freshnessMinutes(minutes: Int): Int = when (mode(minutes)) {
        Mode.LIVE, Mode.CHAIN -> CHAIN_MINUTES.toInt() + CHAIN_GRACE_MINUTES
        Mode.PERIODIC -> minutes.coerceAtLeast(1)
    }

    /**
     * Reads a persisted interval. Values written by older builds (15, 30, 60) are unchanged;
     * an unknown or hand-edited value is snapped to the nearest choice so the setting always
     * has a matching option in the UI.
     */
    fun decode(minutes: Int): Int = when {
        minutes <= LIVE -> LIVE
        minutes <= 10 -> FIVE_MINUTES
        minutes < 23 -> FIFTEEN_MINUTES
        minutes < 45 -> THIRTY_MINUTES
        else -> SIXTY_MINUTES
    }
}
