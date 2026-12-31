package io.github.rhlshlt.expensetracker

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.settings.AppLock
import io.github.rhlshlt.expensetracker.settings.AskFingerprint
import io.github.rhlshlt.expensetracker.settings.LockDelay
import io.github.rhlshlt.expensetracker.settings.LockKind
import io.github.rhlshlt.expensetracker.settings.PinResult
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLockTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var now = 1_000_000L
    private val preferences = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("lock-test", Context.MODE_PRIVATE)

    private fun newLock() = AppLock(preferences, uptime = { now }, clock = { now })

    private fun lockWithPin() = newLock().also { runBlocking { it.setPin(PIN) } }

    @Test
    fun `the lock is off until a PIN is set and then survives a restart`() {
        assertFalse(newLock().isLocked.value)
        assertFalse("setting a PIN does not lock the user out", lockWithPin().isLocked.value)

        assertTrue("the app starts locked", newLock().isLocked.value)
        assertFalse("the PIN is not stored", preferences.all.toString().contains(PIN))
    }

    @Test
    fun `it locks after the chosen time out of sight`() {
        val lock = lockWithPin()

        lock.onHidden()
        now += 59_000
        lock.onShown()
        assertFalse(lock.isLocked.value)

        lock.onHidden()
        now += 60_000
        lock.onShown()
        assertTrue(lock.isLocked.value)

        lock.unlockWithFingerprint()
        lock.setDelay(LockDelay.Immediately)
        lock.onHidden()
        lock.onShown()
        assertTrue(lock.isLocked.value)
    }

    @Test
    fun `wrong PINs lead to waiting, even after a restart or a changed clock`() = runBlocking {
        lockWithPin()
        val lock = newLock()
        assertEquals((4 downTo 1).map { PinResult.Wrong(it) }, List(4) { lock.unlock("999999") })
        assertEquals(PinResult.Wait(Duration.ofSeconds(30)), lock.unlock("999999"))

        assertTrue("the right PIN has to wait too", newLock().unlock(PIN) is PinResult.Wait)
        now -= 500_000
        assertTrue("setting the clock back does not help", newLock().unlock(PIN) is PinResult.Wait)

        now += 600_000
        assertEquals(PinResult.Correct, lock.unlock(PIN))
        assertFalse(lock.isLocked.value)
        assertEquals("counting starts again", PinResult.Wrong(4), lock.unlock("999999"))
    }

    @Test
    fun `a locked app shows nothing until the PIN is entered`() {
        lockWithPin()
        show(newLock())

        compose.onNodeWithText("See where your money goes").assertDoesNotExist()
        compose.onNodeWithText("PIN").performTextInput("999999")
        waitForText("Wrong PIN. 4 tries left.")

        compose.onNodeWithText("PIN").performTextInput(PIN)
        waitForText("See where your money goes")
    }

    @Test
    fun `a fingerprint unlocks the app`() {
        lockWithPin()
        show(newLock(), askFingerprint = { onSuccess -> onSuccess() })

        compose.onNodeWithText("See where your money goes").assertIsDisplayed()
    }

    @Test
    fun `an entry being typed is still there after unlocking`() {
        val lock = lockWithPin().apply { setDelay(LockDelay.Immediately) }
        show(lock)
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Amount").performTextInput("84")

        compose.runOnUiThread {
            lock.onHidden()
            lock.onShown()
        }
        field("Amount").assertDoesNotExist()
        compose.runOnUiThread { lock.unlockWithFingerprint() }

        field("Amount").assertTextContains("84")
    }

    @Test
    fun `turning the lock off needs the PIN`() {
        val lock = lockWithPin()
        show(lock)
        compose.onNodeWithContentDescription("Settings").performClick()
        button("App lock").performScrollTo().performClick()
        button("Turn off").performScrollTo().performClick()

        field("Current PIN").performTextInput("999999")
        waitForText("That PIN was not accepted")
        assertTrue(lock.settings.value.isOn)

        field("Current PIN").performTextInput(PIN)
        waitForText("Turn on")
        assertFalse(newLock().isLocked.value)
    }

    @Test
    fun `an obvious or mistyped PIN is refused`() {
        val lock = newLock()
        show(lock)
        compose.onNodeWithContentDescription("Settings").performClick()
        button("App lock").performScrollTo().performClick()

        field("New PIN").performTextInput("123456")
        button("Turn on").performScrollTo().performClick()
        compose.onNodeWithText("This is one of the first PINs anyone would try").assertExists()
        assertFalse(lock.settings.value.isOn)
    }

    @Test
    fun `the phone's lock needs no PIN and survives a restart`() {
        val lock = lockWithPin()
        lock.usePhoneLock()
        assertFalse("choosing it does not lock the user out", lock.isLocked.value)

        val restarted = newLock()
        assertTrue(restarted.isLocked.value)
        assertEquals(LockKind.Phone, restarted.settings.value.kind)
        assertFalse("the old PIN is forgotten", preferences.contains("hash"))
        assertTrue("and opens nothing", runBlocking { restarted.unlock(PIN) } is PinResult.Wrong)
        assertTrue(restarted.isLocked.value)

        restarted.turnOff()
        assertFalse(newLock().isLocked.value)
    }

    @Test
    fun `a new PIN replaces the phone's lock`() {
        val lock = newLock().apply { usePhoneLock() }
        runBlocking { lock.setPin(PIN) }
        assertEquals(LockKind.Pin, newLock().settings.value.kind)
        assertTrue(newLock().isLocked.value)
    }

    @Test
    fun `Android's own PIN screen does not lock the app again`() {
        val lock = newLock().apply {
            usePhoneLock()
            setDelay(LockDelay.Immediately)
            onHidden()
            onShown()
        }
        assertTrue(lock.isLocked.value)

        lock.onHidden() // Android's PIN screen covers the app
        lock.unlockWithFingerprint()
        lock.onShown()
        assertFalse(lock.isLocked.value)

        lock.onHidden()
        lock.onShown()
        assertTrue("leaving later locks as usual", lock.isLocked.value)
    }

    @Test
    fun `with the phone's lock the app opens only after Android confirmed`() {
        newLock().usePhoneLock()
        var confirm: (() -> Unit)? = null
        show(newLock(), askPhoneLock = { confirm = it })

        compose.onNodeWithText("The app is locked").assertIsDisplayed()
        compose.onNodeWithText("See where your money goes").assertDoesNotExist()
        compose.onNodeWithText("PIN").assertDoesNotExist()

        compose.runOnUiThread { checkNotNull(confirm)() }
        compose.onNodeWithText("See where your money goes").assertIsDisplayed()
    }

    @Test
    fun `without a lock on the phone the app stays closed`() {
        newLock().usePhoneLock()
        show(newLock())

        button("Open phone settings").assertIsDisplayed()
        button("Unlock").assertDoesNotExist()
        compose.onNodeWithText("See where your money goes").assertDoesNotExist()
    }

    @Test
    fun `the phone's lock is turned on only after Android confirmed`() {
        val lock = newLock()
        var confirm: (() -> Unit)? = null
        show(lock, askPhoneLock = { confirm = it })
        compose.onNodeWithContentDescription("Settings").performClick()
        button("App lock").performScrollTo().performClick()

        button("Use phone lock").performScrollTo().performClick()
        assertFalse(lock.settings.value.isOn)
        compose.runOnUiThread { checkNotNull(confirm)() }
        compose.onNodeWithText("The lock is on").assertIsDisplayed()
        assertEquals(LockKind.Phone, lock.settings.value.kind)

        confirm = null
        button("Turn off").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue("turning it off asks first", lock.settings.value.isOn)
        compose.runOnUiThread { checkNotNull(confirm)() }
        compose.waitForIdle()
        assertFalse(lock.settings.value.isOn)
    }

    @Test
    fun `changing from a PIN to the phone's lock needs the PIN first`() {
        val lock = lockWithPin()
        var confirm: (() -> Unit)? = null
        show(lock, askPhoneLock = { confirm = it })
        compose.onNodeWithContentDescription("Settings").performClick()
        button("App lock").performScrollTo().performClick()
        button("Use phone lock instead").performScrollTo().performClick()
        assertEquals("the phone is not asked yet", null, confirm)

        field("Current PIN").performTextInput(PIN)
        compose.waitUntil(10_000) { confirm != null }
        assertEquals(LockKind.Pin, lock.settings.value.kind)
        compose.runOnUiThread { checkNotNull(confirm)() }
        compose.waitForIdle()
        assertEquals(LockKind.Phone, lock.settings.value.kind)
    }

    private fun show(lock: AppLock, askFingerprint: AskFingerprint? = null, askPhoneLock: AskFingerprint? = null) =
        compose.setContent { ExpenseTheme { ExpenseApp(lock, askFingerprint, askPhoneLock) } }

    /** Checking a PIN is slow on purpose and happens on another thread. */
    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())

    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())

    private companion object {
        const val PIN = "402817"
    }
}
