package io.github.sebytzr16.stockwidget.system

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.sebytzr16.stockwidget.StockApp
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.repository
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

abstract class AppLockActivity : FragmentActivity() {
    private val request: AppLockAuthenticator.Request by viewModels()
    private val session get() = (application as StockApp).appLockSession
    private lateinit var authenticator: AppLockAuthenticator
    private var lockScreenComposed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authenticator = AppLockAuthenticator(this, request) { purpose ->
            session.authenticate()
            if (purpose == AppLockAuthenticator.Purpose.ENABLE) onAppLockEnableAuthenticated()
        }
        val user = repository.user
        applyScreenPrivacy(user.value.settings.hideAppContent)
        lifecycleScope.launch {
            user.map { it.settings.hideAppContent }.distinctUntilChanged().collect(::applyScreenPrivacy)
        }
        // On returning to a locked app, wait for Compose to replace the previous content.
        window.decorView.viewTreeObserver.addOnPreDrawListener {
            lockScreenComposed || !requiresUnlock(user.value)
        }
    }

    override fun onStart() {
        session.activityStarted()
        super.onStart()
    }

    override fun onStop() {
        session.activityStopped()
        super.onStop()
    }

    protected fun unlockApp() = authenticator.authenticate(AppLockAuthenticator.Purpose.UNLOCK)

    protected fun authenticateAppLockEnable() = authenticator.authenticate(AppLockAuthenticator.Purpose.ENABLE)

    protected open fun onAppLockEnableAuthenticated() {}

    @Composable
    protected fun AppLockContent(content: @Composable (UserData, Boolean) -> Unit) {
        val user by repository.user.collectAsStateWithLifecycle()
        val locked = requiresUnlock(user)
        content(user, locked)
        SideEffect { lockScreenComposed = locked }
    }

    private fun requiresUnlock(user: UserData) = user.settings.appLockEnabled && !session.authenticated

    private fun applyScreenPrivacy(hide: Boolean) {
        if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
