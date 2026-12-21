package io.github.rhlshlt.expensetracker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppUpdatesTest {

    private val preferences = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("updates-test", Context.MODE_PRIVATE)
    private var website: String? = null
    private var requests = 0
    private var time = Duration.ofDays(20_000).toMillis()

    private fun updates(installed: String? = "0.9.2") = AppUpdates(
        preferences,
        installed,
        fetch = {
            requests++
            website
        },
        now = { time },
    )

    private fun pass(duration: Duration) {
        time += duration.toMillis()
    }

    @Test
    fun `only a higher version is offered`() = runBlocking {
        val cases = mapOf(
            "0.9.1" to null,
            "0.9.2" to null,
            "0.9.3\n" to "0.9.3",
            "0.10.0" to "0.10.0",
            "1.0.0" to "1.0.0",
        )
        for ((latest, offered) in cases) {
            website = latest
            val updates = updates()
            updates.check()
            assertEquals(latest, offered, updates.newVersion.value)
            pass(Duration.ofDays(1))
        }
    }

    @Test
    fun `the website is asked once a day, and the answer is remembered`() = runBlocking {
        website = "0.9.3"
        updates().check()
        pass(Duration.ofHours(23))
        val reopened = updates()
        assertEquals("0.9.3", reopened.newVersion.value)
        reopened.check()
        assertEquals(1, requests)

        pass(Duration.ofHours(1))
        reopened.check()
        assertEquals(2, requests)
    }

    @Test
    fun `without an answer, or with a strange one, nothing is shown and it asks again`() = runBlocking {
        val updates = updates()
        for (answer in listOf(null, "", "<html>Sign in to Wi-Fi</html>", "9.9", "99999.0.0", "1.0.0 https://example.com")) {
            website = answer
            updates.check()
            assertNull(answer, updates.newVersion.value)
        }
        assertEquals(6, requests)
    }

    @Test
    fun `later hides it for three days`() = runBlocking {
        website = "0.9.3"
        val updates = updates()
        updates.check()
        updates.later()
        assertNull(updates.newVersion.value)

        pass(Duration.ofDays(2))
        updates.check()
        assertNull(updates.newVersion.value)
        assertNull(updates().newVersion.value)

        pass(Duration.ofDays(1))
        updates.check()
        assertEquals("0.9.3", updates.newVersion.value)
    }

    @Test
    fun `it is gone after updating`() = runBlocking {
        website = "0.9.3"
        updates().check()
        assertNull(updates(installed = "0.9.3").newVersion.value)
    }

    @Test
    fun `the test version never asks`() = runBlocking {
        website = "0.9.3"
        val updates = updates(installed = null)
        updates.check()
        assertNull(updates.newVersion.value)
        assertEquals(0, requests)
    }
}
