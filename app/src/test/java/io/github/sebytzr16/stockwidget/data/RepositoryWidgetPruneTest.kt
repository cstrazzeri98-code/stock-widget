package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RepositoryWidgetPruneTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    @Test fun removingWidgetsPrunesTheirDetachedRawConfigs() {
        val store = FileStore(temp.root)
        store.saveUser(UserData(
            widgetConfigsRaw = mapOf(5 to """{"v":1,"k":"TWO"}""", 6 to """{"v":1,"k":"LIST"}"""),
            detachedWidgetIds = setOf(5, 6),
        ))
        val repository = Repository(store, Offline, scope, Silent, Dispatchers.Unconfined)
        repository.removeWidgets(listOf(5))
        val user = repository.user.value
        assertEquals(setOf(6), user.widgetConfigsRaw.keys)
        assertEquals(setOf(6), user.detachedWidgetIds)
    }

    private object Offline : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
        override suspend fun quote(symbol: String, name: String?, previous: Quote?) = unavailable
        override suspend fun history(symbol: String, range: ChartRange) = unavailable
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean) = unavailable
    }

    private object Silent : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
