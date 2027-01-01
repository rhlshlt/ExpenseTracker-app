package io.github.rhlshlt.expensetracker.groups

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val groupsModule = module {
    viewModel { GroupsViewModel(get()) }
    viewModel { parameters -> GroupViewModel(parameters.get(), get(), get()) }
    viewModel { parameters -> HistoryViewModel(parameters.get(), get()) }
    viewModel { parameters -> GroupEditorViewModel(parameters.getOrNull(), get(), get()) }
    viewModel { parameters ->
        val ids = parameters.values.filterIsInstance<String>()
        val draft = parameters.values.filterIsInstance<io.github.rhlshlt.expensetracker.personal.EntryDraft>().firstOrNull()
        SharedExpenseViewModel(ids.first(), ids.getOrNull(1), get(), get(), get(), get(), draft = draft)
    }
    viewModel { parameters -> CommentsViewModel(parameters.get(0), parameters.get(1), get()) }
    viewModel { parameters ->
        val ids = parameters.values.filterIsInstance<String>()
        InviteViewModel(ids.first(), ids.getOrNull(1), get())
    }
    viewModel { parameters -> PeopleViewModel(parameters.get(), get(), get(), get()) }
    viewModel { parameters -> GroupReportViewModel(parameters.get(), get(), get()) }
    viewModel { parameters -> JoinViewModel(parameters.get(), get(), get()) }
    viewModel { parameters -> WhoViewModel(parameters.get(), get(), get()) }
    viewModel { parameters -> SettlementViewModel(parameters.get(), get(), get()) }
}
