package io.github.sebytzr16.stockwidget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.sebytzr16.stockwidget.core.DeepLinks
import io.github.sebytzr16.stockwidget.system.AppLockActivity
import io.github.sebytzr16.stockwidget.system.Shortcuts
import io.github.sebytzr16.stockwidget.ui.AppRoot
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.Routes
import io.github.sebytzr16.stockwidget.ui.theme.StockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppLockActivity() {

    private val vm: AppViewModel by viewModels()
    private var pendingRoutes by mutableStateOf<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        preferHighestRefreshRate()
        // After recreation a consumed launch intent must not replace the restored back stack.
        pendingRoutes = if (savedInstanceState == null) listOfNotNull(routeFor(intent))
        else savedInstanceState.getStringArrayList(PENDING_ROUTES).orEmpty()
        setContent {
            AppLockContent { user, locked ->
                StockTheme(user.settings) {
                    AppRoot(
                        vm = vm,
                        pendingRoutes = pendingRoutes,
                        onRoutesHandled = { count -> pendingRoutes = pendingRoutes.drop(count) },
                        onUnlock = if (locked) ::unlockApp else null,
                        onAppLockChange = { enabled ->
                            if (enabled) authenticateAppLockEnable()
                            else savePrivacySettings(appLockEnabled = false)
                        },
                        onHideAppContentChange = { savePrivacySettings(hideAppContent = it) },
                    )
                }
            }
        }
        if (savedInstanceState == null) {
            lifecycleScope.launch(Dispatchers.Default) { Shortcuts.update(applicationContext, repository.user.value) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeFor(intent)?.let { pendingRoutes = pendingRoutes + it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(PENDING_ROUTES, ArrayList(pendingRoutes))
    }

    override fun onResume() {
        super.onResume()
        vm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        vm.onBackground()
    }

    override fun onAppLockEnableAuthenticated() = savePrivacySettings(appLockEnabled = true)

    private fun savePrivacySettings(appLockEnabled: Boolean? = null, hideAppContent: Boolean? = null) {
        val context = applicationContext
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            if (!context.repository.updatePrivacySettings(appLockEnabled, hideAppContent)) {
                Toast.makeText(context, R.string.msg_user_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Asks for the screen's fastest mode at the current resolution (120 Hz on most phones that
     * have it), so scrolling and the chart run smoothly instead of at the default 60 Hz.
     */
    private fun preferHighestRefreshRate() {
        @Suppress("DEPRECATION")
        val display = (if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
        val current = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    private fun routeFor(intent: Intent?): String? = when {
        intent == null -> null
        intent.action == ACTION_OPEN -> intent.getStringExtra(EXTRA_SYMBOL)?.takeIf { it.isNotBlank() }?.let(Routes::detail)
        intent.action == ACTION_SEARCH -> Routes.SEARCH
        intent.action == ACTION_PORTFOLIO -> Routes.PORTFOLIO
        intent.action == Intent.ACTION_VIEW -> deepLinkSymbol(intent)?.let(Routes::detail)
        else -> null
    }

    /** The symbol of a stockwidget://symbol/<ticker> link, or null when it is not a valid one. */
    private fun deepLinkSymbol(intent: Intent): String? {
        val data = intent.data ?: return null
        if (!DeepLinks.isSymbolLink(data.scheme, data.host)) return null
        val symbol = data.pathSegments?.singleOrNull() ?: return null
        return symbol.takeIf(DeepLinks::isValidSymbol)
    }

    companion object {
        const val ACTION_OPEN = "io.github.sebytzr16.stockwidget.OPEN"
        const val ACTION_SEARCH = "io.github.sebytzr16.stockwidget.SEARCH"
        const val ACTION_PORTFOLIO = "io.github.sebytzr16.stockwidget.PORTFOLIO"
        private const val EXTRA_SYMBOL = "symbol"
        private const val PENDING_ROUTES = "pending_routes"

        /** Opens a stock's detail. The data URI keeps PendingIntents for different stocks apart. */
        fun openSymbolIntent(context: Context, symbol: String): Intent =
            openTemplateIntent(context).setData(symbolUri(symbol)).putExtra(EXTRA_SYMBOL, symbol)

        /** The list widget's row-click template; each row adds its stock via [openFillIn]. */
        fun openTemplateIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        fun openFillIn(symbol: String): Intent = Intent().setData(symbolUri(symbol)).putExtra(EXTRA_SYMBOL, symbol)

        private fun symbolUri(symbol: String): Uri = Uri.parse("stockwidget://symbol/" + Uri.encode(symbol))

        fun searchIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_SEARCH)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** Opens the portfolio screen, e.g. from a portfolio-value alert notification. */
        fun openPortfolioIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_PORTFOLIO)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
