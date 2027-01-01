package io.github.rhlshlt.expensetracker.personal

import io.github.rhlshlt.expensetracker.domain.BankMessage
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val personalModule = module {
    viewModel { HomeViewModel(get(), get(), get(), get(), get()) }
    viewModel { parameters -> EntriesViewModel(get(), parameters.getOrNull()) }
    viewModel { AnalyticsViewModel(get(), get()) }
    viewModel { parameters ->
        EntryEditorViewModel(
            parameters.getOrNull<String>(),
            get(),
            get(),
            get(),
            message = parameters.getOrNull<BankMessage>(),
            draft = parameters.getOrNull<EntryDraft>(),
        )
    }
    viewModel { LoansViewModel(get()) }
    viewModel { parameters -> LoanViewModel(parameters.get(), get(), get()) }
    viewModel { parameters ->
        LoanEditorViewModel(parameters.getOrNull<String>(), get(), get(), get(), draft = parameters.getOrNull<EntryDraft>())
    }
    viewModel { parameters -> LoanReturnViewModel(parameters.get(), get(), get()) }
    viewModel { DestinationsViewModel(get(), get(), get()) }
    viewModel { parameters -> AccountEditorViewModel(parameters.getOrNull(), get()) }
    viewModel { CategoriesViewModel(get()) }
    viewModel { BackupViewModel(get()) }
    viewModel { DriveBackupViewModel(get()) }
    viewModel { ExportViewModel(get()) }
    viewModel { RecurringViewModel(get(), get()) }
    viewModel { parameters -> RuleEditorViewModel(parameters.getOrNull(), get(), get()) }
    viewModel { BudgetsViewModel(get(), get()) }
    viewModel { RecentlyDeletedViewModel(get()) }
    viewModel { parameters ->
        val target = parameters.get<CategoryTarget>()
        CategoryEditorViewModel(target.id, target.newKind, get())
    }
}
