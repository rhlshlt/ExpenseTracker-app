package io.github.rhlshlt.expensetracker

import androidx.compose.material3.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Pictures of an app nobody has used yet. See [ScreenshotTest] for the others. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstTimeScreenshotTest {

    @get:Rule
    val storage = FakeRepositoryRule()

    @Before
    fun signOut() {
        storage.accounts.status.value = AccountStatus.SignedOut
    }

    @Test
    fun home() = capture("home-first")

    @Test
    fun homeHindiDark() = capture("home-first-hindi-dark", "+hi-night")

    private fun capture(name: String, qualifiers: String? = null) {
        qualifiers?.let(RuntimeEnvironment::setQualifiers)
        captureRoboImage("build/outputs/roborazzi/$name.png") {
            ExpenseTheme { Surface { ExpenseApp(openLock(), null) } }
        }
    }
}
