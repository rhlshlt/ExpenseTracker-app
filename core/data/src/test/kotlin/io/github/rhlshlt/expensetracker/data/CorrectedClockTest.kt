package io.github.rhlshlt.expensetracker.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CorrectedClockTest {

    private val preferences = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("clock-test", Context.MODE_PRIVATE)
    private var phoneTime = 10_000_000L
    private val clock = CorrectedClock(preferences) { phoneTime }

    @Test
    fun `a wrong clock is corrected, also after restarting`() {
        assertEquals(10_000_000L, clock.now())
        clock.learn(6_400_000) // the phone is an hour ahead
        assertEquals(6_400_000L, clock.now())
        phoneTime += 500
        assertEquals(6_400_500L, CorrectedClock(preferences) { phoneTime }.now())
    }

    @Test
    fun `small differences are ignored and a clock that was set right again counts`() {
        clock.learn(10_002_000)
        assertEquals(10_000_000L, clock.now())
        clock.learn(6_400_000)
        phoneTime = 6_401_000
        clock.learn(6_401_500)
        assertEquals(6_401_000L, clock.now())
    }
}
