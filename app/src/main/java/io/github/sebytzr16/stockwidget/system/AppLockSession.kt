package io.github.sebytzr16.stockwidget.system

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.sebytzr16.stockwidget.core.appLockTimedOut

/** In-memory authentication state shared across activity recreation in the same process. */
internal class AppLockSession {
    var authenticated by mutableStateOf(false)
        private set

    private var backgroundedAt: Long? = null
    private var startedActivities = 0

    fun activityStarted() {
        if (startedActivities++ == 0) {
            if (appLockTimedOut(backgroundedAt, SystemClock.elapsedRealtime())) authenticated = false
            backgroundedAt = null
        }
    }

    fun activityStopped() {
        if (--startedActivities == 0) backgroundedAt = SystemClock.elapsedRealtime()
    }

    fun authenticate() {
        // A credential result can arrive before the activity starts.
        if (startedActivities == 0) backgroundedAt = SystemClock.elapsedRealtime()
        authenticated = true
    }
}
