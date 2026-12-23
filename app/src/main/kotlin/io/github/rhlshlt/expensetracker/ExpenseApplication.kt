package io.github.rhlshlt.expensetracker

import android.app.Application
import androidx.glance.appwidget.updateAll
import io.github.rhlshlt.expensetracker.data.AccountRepository
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.dataModule
import io.github.rhlshlt.expensetracker.groups.groupsModule
import io.github.rhlshlt.expensetracker.personal.personalModule
import io.github.rhlshlt.expensetracker.settings.AppLock
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class ExpenseApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@ExpenseApplication)
            modules(dataModule, personalModule, groupsModule, appModule)
        }
        DailyWorker.schedule(this)
        Firebase.start(this)
        // After signing in, the server learns where to tell this phone about changes in groups.
        MainScope().launch {
            get<AccountRepository>().status.filter { it != AccountStatus.Loading }.map { it is AccountStatus.SignedIn }
                .distinctUntilChanged()
                .collect { isSignedIn ->
                    if (isSignedIn) {
                        Firebase.register(get())
                    } else {
                        get<GroupNotifications>().clear()
                        Firebase.stop(get())
                    }
                }
        }
        // Shows or hides the widget's amounts as soon as the lock is turned on or off.
        MainScope().launch {
            get<AppLock>().settings.map { it.isOn }.distinctUntilChanged().drop(1)
                .collect { SpendingWidget().updateAll(this@ExpenseApplication) }
        }
    }
}
