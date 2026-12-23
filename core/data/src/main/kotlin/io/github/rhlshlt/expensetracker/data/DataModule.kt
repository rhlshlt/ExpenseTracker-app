package io.github.rhlshlt.expensetracker.data

import android.content.Context
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val dataModule = module {
    single { DatabaseKeyStore(androidContext(), ExpenseDatabase.NAME) }
    single {
        val context = androidContext()
        val keyStore = get<DatabaseKeyStore>()
        DatabaseProvider(
            starterAccountName = context.getString(R.string.starter_account_name),
            open = {
                SqlCipherBackupRepository.finishRestore(context)
                ExpenseDatabase.open(context, keyStore.getOrCreate())
            },
        )
    }
    single { CorrectedClock(androidContext().getSharedPreferences("clock", Context.MODE_PRIVATE)) }
    single<PersonalRepository> { RoomPersonalRepository(get(), now = get<CorrectedClock>()::now) }
    single<GroupsRepository> { RoomGroupsRepository(get(), now = get<CorrectedClock>()::now) }
    single<LoansRepository> { RoomLoansRepository(get(), now = get<CorrectedClock>()::now) }
    single<PlanningRepository> { RoomPlanningRepository(get(), now = get<CorrectedClock>()::now) }
    single { SupabaseConnection(androidContext()) }
    single<AccountRepository> {
        SupabaseAccountRepository(
            connection = get(),
            drive = GoogleDrive(androidContext()),
            preferences = androidContext().getSharedPreferences("account", Context.MODE_PRIVATE),
            forgetSync = { get<DatabaseProvider>().get().sync().clear() },
            stopPush = { get<PushRepository>().unregister() },
        )
    }
    single<SyncRepository> {
        val connection = get<SupabaseConnection>()
        val clock = get<CorrectedClock>()
        val scope = this
        EncryptedSyncRepository(
            provider = get(),
            server = SupabaseSyncServer(connection),
            accountKey = connection::accountKey,
            learnTime = clock::learn,
            now = clock::now,
            later = getOrNull<SyncLater>(),
            onNews = { news -> scope.getOrNull<NewsListener>()?.show(news) },
        )
    }
    single {
        val keyStore = get<DatabaseKeyStore>()
        SqlCipherBackupRepository(androidContext(), get(), databaseKey = keyStore::getOrCreate)
    }
    single<BackupRepository> { get<SqlCipherBackupRepository>() }
    single<InviteRepository> {
        val connection = get<SupabaseConnection>()
        EncryptedInviteRepository(get(), SupabaseInviteServer(connection), connection, get(), now = get<CorrectedClock>()::now)
    }
    single<PushRepository> {
        SupabasePushRepository(get(), androidContext().getSharedPreferences("push", Context.MODE_PRIVATE))
    }
    single<MembersRepository> { EncryptedMembersRepository(get(), SupabaseInviteServer(get()), get()) }
    single<DriveBackupRepository> {
        EncryptedDriveBackupRepository(
            files = get<SqlCipherBackupRepository>(),
            drive = GoogleDrive(androidContext()),
            account = get<SupabaseConnection>(),
            preferences = androidContext().getSharedPreferences("drive-backup", Context.MODE_PRIVATE),
        )
    }
}
