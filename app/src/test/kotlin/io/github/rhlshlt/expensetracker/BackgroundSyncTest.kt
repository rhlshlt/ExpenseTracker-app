package io.github.rhlshlt.expensetracker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackgroundSyncTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun start() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().build())
    }

    @Test
    fun `several held back changes become one announcement, after the server's pause`() = runBlocking {
        val background = BackgroundSync(context)
        repeat(3) { background.announce("goa") }
        background.announce("flat")

        for (group in listOf("goa", "flat")) {
            val work = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow("announce-$group")
                .first { it.isNotEmpty() }.single()
            assertEquals(WorkInfo.State.ENQUEUED, work.state)
            assertEquals(35_000L, work.initialDelayMillis)
            assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        }
    }
}
