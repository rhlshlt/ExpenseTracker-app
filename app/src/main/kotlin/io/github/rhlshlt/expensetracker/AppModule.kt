package io.github.rhlshlt.expensetracker

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.rhlshlt.expensetracker.data.NewsListener
import io.github.rhlshlt.expensetracker.data.SyncLater
import io.github.rhlshlt.expensetracker.personal.EntryMemory
import io.github.rhlshlt.expensetracker.personal.EntryStart
import io.github.rhlshlt.expensetracker.personal.UsedMessages
import io.github.rhlshlt.expensetracker.settings.AccountViewModel
import io.github.rhlshlt.expensetracker.settings.AppLock
import io.github.rhlshlt.expensetracker.settings.ThemeSettings
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** The test version has another ID and is not on the website. */
private const val FINAL_APP = "io.github.rhlshlt.expensetracker"

val appModule = module {
    single { AppLock(androidContext().getSharedPreferences("lock", Context.MODE_PRIVATE)) }
    single { ThemeSettings(androidContext().getSharedPreferences("theme", Context.MODE_PRIVATE)) }
    single { EntryMemory(get(), get()) }
    single { EntryStart(androidContext().getSharedPreferences("entry-start", Context.MODE_PRIVATE)) }
    single { UsedMessages(androidContext().getSharedPreferences("used-messages", Context.MODE_PRIVATE)) }
    viewModel { AccountViewModel(get(), get()) }
    single { GroupNotifications(androidContext(), get()) }
    single<NewsListener> { get<GroupNotifications>() }
    single<SyncLater> { BackgroundSync(androidContext()) }
    single {
        BudgetAlerts(
            androidContext(),
            get(),
            get(),
            get(),
            androidContext().getSharedPreferences("budget-alerts", Context.MODE_PRIVATE),
        )
    }
    single {
        LoanReminders(androidContext(), get(), get(), androidContext().getSharedPreferences("loan-reminders", Context.MODE_PRIVATE))
    }
    single {
        MessageDetector(
            androidContext(),
            get(),
            get(),
            androidContext().getSharedPreferences("bank-messages", Context.MODE_PRIVATE),
        )
    }
    single {
        val context = androidContext()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        AppUpdates(
            context.getSharedPreferences("updates", Context.MODE_PRIVATE),
            installed = version.takeIf {
                context.packageName == FINAL_APP && context.resources.getBoolean(R.bool.updates_from_website)
            },
        )
    }
    viewModel {
        AppViewModel(
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            onEntriesChanged = {
                SpendingWidget().updateAll(androidContext())
                get<BudgetAlerts>().check()
            },
        )
    }
}
