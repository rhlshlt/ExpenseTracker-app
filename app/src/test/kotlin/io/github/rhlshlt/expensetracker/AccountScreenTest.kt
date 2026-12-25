package io.github.rhlshlt.expensetracker

import android.app.PendingIntent
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.data.AccountException
import io.github.rhlshlt.expensetracker.data.AccountProblem
import io.github.rhlshlt.expensetracker.data.AccountRepository
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.KeyStatus
import io.github.rhlshlt.expensetracker.data.SyncRepository
import io.github.rhlshlt.expensetracker.data.SyncState
import io.github.rhlshlt.expensetracker.data.SyncStatus
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import io.github.rhlshlt.expensetracker.settings.AccountScreen
import io.github.rhlshlt.expensetracker.settings.AccountViewModel
import io.github.rhlshlt.expensetracker.settings.GoogleResult
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val accounts = FakeAccounts()
    private val viewModel = AccountViewModel(accounts, FakeSync())

    @Test
    fun `a new user signs in and has to prove the recovery code was written down`() {
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()
        button("Use a recovery code instead").performClick()
        val groups = checkNotNull(viewModel.state.value.newCode).groups

        field("Part 2").performScrollTo().performTextInput("XXXX")
        field("Part 5").performScrollTo().performTextInput(groups[4])
        button("I have saved it").performScrollTo().performClick()
        assertNull("nothing is stored yet", accounts.code)

        field("Part 2").performScrollTo().performTextReplacement(groups[1].lowercase())
        button("I have saved it").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(groups, accounts.code?.groups)
        compose.onNodeWithText("Your account is ready.").assertExists()
        assertNull("the code is forgotten", viewModel.state.value.newCode)
    }

    @Test
    fun `a new user keeps the key in Google Drive and writes nothing down`() {
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()
        button("Keep my key in Google Drive").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Your key is in your Google Drive. You don't need a recovery code.").assertExists()
        assertEquals(accounts.code, accounts.driveCode)
        assertNull("no code to write down", viewModel.state.value.newCode)
        assertEquals(true, (accounts.status.value as AccountStatus.SignedIn).keyInDrive)
        button("Use a recovery code instead").performScrollTo().assertExists()
    }

    @Test
    fun `when every place is taken, a new user is told that the app still works`() {
        accounts.isFull = true
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()
        button("Keep my key in Google Drive").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Sync is full right now. You can keep using HisaabSaathi on this phone", substring = true).assertExists()
        assertNull("no account was made", accounts.code)

        accounts.rememberInvitation("https://rhlshlt.github.io/join/#good")
        button("Keep my key in Google Drive").performScrollTo().performClick()
        compose.onNodeWithText("Your account is ready.").assertExists()
    }

    @Test
    fun `a new phone opens with Google Drive by itself`() {
        val hidden = RecoveryCode.create()
        accounts.code = hidden
        accounts.driveCode = hidden
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()
        compose.waitForIdle()

        assertEquals(KeyStatus.Ready, (accounts.status.value as AccountStatus.SignedIn).keys)
    }

    @Test
    fun `without a key in Drive, the other ways are offered`() {
        accounts.code = RecoveryCode.create()
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()
        button("Unlock with Google Drive").performClick()

        compose.onNodeWithText("Google Drive has no key for this account.", substring = true).assertExists()
        button("Use your other phone instead").performScrollTo().assertExists()
        field("Recovery code").performScrollTo().assertExists()
    }

    @Test
    fun `someone with a recovery code can stop needing it`() {
        accounts.code = RecoveryCode.create()
        accounts.set(KeyStatus.Ready)
        show(GoogleResult.Token("token", "nonce"))
        button("Keep my key in Google Drive").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(accounts.code, accounts.driveCode)
        button("Use a recovery code instead").performScrollTo().assertExists()
    }

    @Test
    fun `a second phone needs the existing code`() {
        val code = RecoveryCode.create()
        accounts.code = code
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()

        field("Recovery code").performScrollTo().performTextInput("not a code")
        button("Unlock").performScrollTo().performClick()
        compose.onNodeWithText("This is not a complete code", substring = true).assertExists()

        field("Recovery code").performScrollTo().performTextReplacement(RecoveryCode.create().text)
        button("Unlock").performScrollTo().performClick()
        compose.onNodeWithText("This code does not belong to this account.").assertExists()

        field("Recovery code").performScrollTo().performTextReplacement(code.text)
        button("Unlock").performScrollTo().performClick()
        compose.onNodeWithText("Your account is ready.").assertExists()
    }

    @Test
    fun `the code can be typed without spaces and is counted`() {
        val code = RecoveryCode.create()
        accounts.code = code
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()

        field("Recovery code").performScrollTo().performTextInput(code.groups.take(6).joinToString("").lowercase())
        compose.onNodeWithText("Characters: 24/28", substring = true).assertExists()
        field("Recovery code").performTextInput(code.groups.last())
        compose.onNodeWithText("Characters: 28/28", substring = true).assertExists()
        compose.onNodeWithText(code.groups.joinToString(" "), substring = true).assertExists()

        button("Unlock").performScrollTo().performClick()
        compose.onNodeWithText("Your account is ready.").assertExists()
    }

    @Test
    fun `cancelling changes nothing and being offline is explained`() {
        show(GoogleResult.Cancelled)
        button("Continue with Google").performClick()
        assertEquals(AccountStatus.SignedOut, accounts.status.value)

        accounts.isOffline = true
        compose.runOnUiThread { viewModel.signIn(GoogleResult.Token("token", "nonce")) }
        compose.onNodeWithText("No connection", substring = true).assertExists()
    }

    @Test
    fun `deleting the account needs a confirmation`() {
        accounts.status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready)
        show(GoogleResult.Cancelled)

        button("Delete account").performScrollTo().performClick()
        assertEquals(KeyStatus.Ready, (accounts.status.value as AccountStatus.SignedIn).keys)
        button("Delete").performClick()
        compose.waitForIdle()

        assertEquals(AccountStatus.SignedOut, accounts.status.value)
    }

    @Test
    fun `signing out keeps the key, unless the user removes it after a warning`() {
        accounts.status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready)
        show(GoogleResult.Cancelled)
        button("Sign out").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(false, accounts.removedKeys)

        accounts.status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready)
        compose.waitForIdle()
        button("Sign out and remove the key from this phone").performScrollTo().performClick()
        compose.onNodeWithText("Remove the key from this phone?").assertExists()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertEquals(true, accounts.removedKeys)
    }

    @Test
    fun `a new phone can be unlocked by scanning its code with the other phone`() {
        accounts.code = RecoveryCode.create()
        show(GoogleResult.Token("token", "nonce"))
        button("Continue with Google").performClick()
        button("Use your other phone instead").performScrollTo().performClick()
        compose.onNodeWithText("Scan this with your other phone").assertExists()

        accounts.isKeySent = true
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasText("This phone is unlocked.")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your account is ready.").assertExists()
    }

    @Test
    fun `only a code from another phone is sent a key`() {
        accounts.status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready)
        show(GoogleResult.Cancelled)
        compose.runOnUiThread { viewModel.sendTransfer("https://example.com/not-ours") }
        compose.onNodeWithText("This is not a code from HisaabSaathi", substring = true).assertExists()
        assertNull(accounts.sent)

        compose.runOnUiThread { viewModel.sendTransfer("evenup-phone:00000000000040008000000000000001.AAAA") }
        compose.onNodeWithText("Sent. The new phone unlocks in a moment.").assertExists()
    }

    private fun show(result: GoogleResult) = compose.setContent {
        ExpenseTheme { AccountScreen(onClose = {}, askGoogle = { result }, viewModel = viewModel) }
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())

    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())
}

class FakeSync : SyncRepository {
    override val status = MutableStateFlow(SyncStatus(SyncState.Synced, lastSyncedAt = 0))
    override suspend fun syncNow() = Unit
    override suspend fun keepSynced() = Unit
    override suspend fun announce(groupId: String) = Unit
}

class FakeAccounts : AccountRepository {
    override val status = MutableStateFlow<AccountStatus>(AccountStatus.SignedOut)
    var code: RecoveryCode? = null
    var isOffline = false

    /** The hidden code in the user's Google Drive, if any. */
    var driveCode: RecoveryCode? = null
    var isDriveAllowed = true
    private var keyInDrive = false

    /** Every place is taken; only an invitation still opens one. */
    var isFull = false
    var invitation: String? = null

    override fun rememberInvitation(link: String) {
        invitation = link
    }

    private fun takePlace() {
        if (isFull && code == null && invitation == null) throw AccountException(AccountProblem.SyncFull)
    }

    override suspend fun signIn(idToken: String, nonce: String) {
        if (isOffline) throw AccountException(AccountProblem.Offline)
        checkKeys()
    }

    override suspend fun checkKeys() =
        set(if (code == null) KeyStatus.NeedsNewCode else KeyStatus.NeedsExistingCode)

    override suspend fun useNewCode(code: RecoveryCode) {
        takePlace()
        this.code = code
        driveCode = null
        keyInDrive = false
        set(KeyStatus.Ready)
    }

    override suspend fun drivePermission(): PendingIntent? =
        if (isDriveAllowed) null else PendingIntent.getActivity(ApplicationProvider.getApplicationContext(), 0, Intent(), PendingIntent.FLAG_IMMUTABLE)

    override suspend fun keepInDrive() {
        if (!isDriveAllowed) throw AccountException(AccountProblem.NeedsDrive)
        takePlace()
        val hidden = RecoveryCode.create()
        code = hidden
        driveCode = hidden
        keyInDrive = true
        set(KeyStatus.Ready)
    }

    override suspend fun unlockFromDrive(): Boolean {
        val hidden = driveCode ?: return false
        if (hidden != code) return false
        keyInDrive = true
        set(KeyStatus.Ready)
        return true
    }

    override suspend fun unlock(code: RecoveryCode): Boolean {
        if (code != this.code) return false
        set(KeyStatus.Ready)
        return true
    }

    var removedKeys: Boolean? = null
    var sent: String? = null
    /** What the other phone does: set to true once it sent the key. */
    var isKeySent = false

    override suspend fun signOut(removeKeys: Boolean) {
        removedKeys = removeKeys
        status.value = AccountStatus.SignedOut
    }

    override suspend fun startTransfer() = "evenup-phone:00000000000040008000000000000001.AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    override suspend fun takeTransfer(): Boolean {
        if (isKeySent) set(KeyStatus.Ready)
        return isKeySent
    }

    override suspend fun sendTransfer(code: String) {
        if (!code.startsWith("evenup-phone:")) throw AccountException(AccountProblem.NotATransfer)
        sent = code
    }

    override suspend fun deleteAccount() = signOut()

    fun set(keys: KeyStatus) {
        status.value = AccountStatus.SignedIn("asha@example.com", keys, keyInDrive)
    }
}
