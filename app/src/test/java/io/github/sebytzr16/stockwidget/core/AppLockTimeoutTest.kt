package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTimeoutTest {
    @Test
    fun noBackgroundTransitionDoesNotTimeOut() {
        assertFalse(appLockTimedOut(backgroundedAt = null, now = 120_000L))
    }

    @Test
    fun backgroundTimeoutStartsAtSixtySeconds() {
        val backgroundedAt = 20_000L
        assertFalse(appLockTimedOut(backgroundedAt, now = 79_999L))
        assertTrue(appLockTimedOut(backgroundedAt, now = 80_000L))
        assertTrue(appLockTimedOut(backgroundedAt, now = 80_001L))
    }
}
