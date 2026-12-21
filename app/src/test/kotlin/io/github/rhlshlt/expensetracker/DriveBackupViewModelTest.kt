package io.github.rhlshlt.expensetracker

import android.app.PendingIntent
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.data.DriveProblem
import io.github.rhlshlt.expensetracker.data.DriveState
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import io.github.rhlshlt.expensetracker.personal.DriveBackupViewModel
import io.github.rhlshlt.expensetracker.personal.DriveMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveBackupViewModelTest {

    private val drive = FakeDriveBackups()
    private val viewModel = DriveBackupViewModel(drive)
    private val state get() = viewModel.state.value

    @Test
    fun `Google asks first and the backup follows by itself`() {
        drive.question = PendingIntent.getActivity(
            InstrumentationRegistry.getInstrumentation().targetContext,
            0,
            Intent(),
            PendingIntent.FLAG_IMMUTABLE,
        )
        viewModel.save()
        assertNotNull(state.question)
        assertEquals(DriveState.Off, drive.status.value.state)

        viewModel.onQuestionShown()
        viewModel.onAnswer(isAllowed = false)
        assertEquals(DriveMessage.NoPermission, state.message)
        assertEquals(DriveState.Off, drive.status.value.state)

        viewModel.save()
        viewModel.onAnswer(isAllowed = true)
        assertEquals(DriveMessage.Saved, state.message)
        assertEquals(DriveState.On, drive.status.value.state)
    }

    @Test
    fun `restoring on a new phone asks for the recovery code`() {
        val code = RecoveryCode.create()
        drive.code = code
        viewModel.find()
        viewModel.check(state.backups.single().id)
        assertEquals("drive-1", state.lockedId)
        assertNull(state.message)

        viewModel.changeCode("nonsense")
        viewModel.checkWithCode()
        assertEquals(DriveMessage.NotACode, state.message)

        viewModel.changeCode(RecoveryCode.create().text)
        viewModel.checkWithCode()
        assertEquals(DriveMessage.WrongCode, state.message)
        assertEquals("the form stays open", "drive-1", state.lockedId)

        viewModel.changeCode(code.text)
        viewModel.checkWithCode()
        assertEquals(3, state.checked?.entryCount)
        assertEquals("the code is forgotten", "", state.code)
    }

    @Test
    fun `problems and an empty Drive are explained`() {
        drive.problem = DriveProblem.DriveFull
        viewModel.save()
        assertEquals(DriveMessage.Full, state.message)

        drive.problem = null
        drive.saved = emptyList()
        viewModel.find()
        assertEquals(DriveMessage.NothingThere, state.message)
    }
}
