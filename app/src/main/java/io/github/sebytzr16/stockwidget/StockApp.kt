package io.github.sebytzr16.stockwidget

import android.app.Application
import android.content.Context
import io.github.sebytzr16.stockwidget.data.Repository
import io.github.sebytzr16.stockwidget.system.AppLockSession
import io.github.sebytzr16.stockwidget.system.Notifier
import io.github.sebytzr16.stockwidget.work.AutoBackupWorker
import io.github.sebytzr16.stockwidget.work.RefreshWorker
import io.github.sebytzr16.stockwidget.work.RecurringWorker

class StockApp : Application() {

    val repository: Repository by lazy { Repository(this) }
    internal val appLockSession = AppLockSession()

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannel(this)
        RefreshWorker.schedule(this, repository.settings.refreshMinutes)
        AutoBackupWorker.schedule(this, repository.settings.autoBackup)
        RecurringWorker.schedule(this)
    }
}

val Context.repository: Repository get() = (applicationContext as StockApp).repository
