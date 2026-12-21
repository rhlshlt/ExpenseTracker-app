package io.github.rhlshlt.expensetracker

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.data.BackupProblem
import io.github.rhlshlt.expensetracker.personal.BackupState
import io.github.rhlshlt.expensetracker.personal.BackupViewModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupViewModelTest {

    private val viewModel = BackupViewModel(FakeBackups())
    private val state get() = viewModel.state.value

    @Test
    fun `a password must be long enough and typed the same twice`() {
        viewModel.change { it.copy(newPassword = "short", repeatedPassword = "short") }
        assertFalse(viewModel.checkNewPassword())

        viewModel.change { it.copy(newPassword = "long enough", repeatedPassword = "long enuogh") }
        assertFalse(viewModel.checkNewPassword())

        viewModel.change { it.copy(repeatedPassword = "long enough") }
        assertTrue(viewModel.checkNewPassword())
    }

    @Test
    fun `saving reports success and forgets the password`() {
        viewModel.change { it.copy(newPassword = "long enough", repeatedPassword = "long enough") }

        viewModel.save { ByteArrayOutputStream() }

        assertTrue(state.message is BackupState.Message.Saved)
        assertEquals(LocalDate.now(), state.lastSaved)
        assertEquals("", state.newPassword)
        assertFalse(state.isWorking)
    }

    @Test
    fun `a file that cannot be opened is explained`() {
        viewModel.save { null }

        assertEquals(BackupState.Message.Failed(BackupProblem.FileFailed), state.message)
        assertNull(state.lastSaved)
    }

    @Test
    fun `restoring needs the right password and a confirmation`() {
        viewModel.change { it.copy(restorePassword = "wrong") }
        viewModel.check { ByteArrayInputStream(ByteArray(1)) }
        assertEquals(BackupState.Message.Failed(BackupProblem.WrongPasswordOrFile), state.message)

        viewModel.change { it.copy(restorePassword = "right password") }
        viewModel.check { ByteArrayInputStream(ByteArray(1)) }
        assertEquals(3, state.found?.entryCount)
        assertFalse(state.shouldRestart)

        viewModel.confirmRestore()
        assertTrue(state.shouldRestart)
    }
}
