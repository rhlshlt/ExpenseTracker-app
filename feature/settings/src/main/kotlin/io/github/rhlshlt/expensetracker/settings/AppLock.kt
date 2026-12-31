package io.github.rhlshlt.expensetracker.settings

import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Base64
import androidx.core.content.edit
import io.github.rhlshlt.expensetracker.domain.FREE_PIN_TRIES
import io.github.rhlshlt.expensetracker.domain.isCompletePin
import io.github.rhlshlt.expensetracker.domain.waitAfterWrongPins
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** How long the app may stay out of sight before it locks. */
enum class LockDelay(val duration: Duration, internal val label: Int) {
    Immediately(Duration.ZERO, R.string.lock_delay_none),
    OneMinute(Duration.ofMinutes(1), R.string.lock_delay_one_minute),
    FiveMinutes(Duration.ofMinutes(5), R.string.lock_delay_five_minutes),
}

/** What opens the app. */
enum class LockKind {
    /** A PIN only for this app, and a fingerprint or face if wanted. */
    Pin,

    /** Whatever opens the phone: fingerprint, face, PIN, pattern or password. The app stores nothing for it. */
    Phone,
}

data class LockSettings(
    val isOn: Boolean = false,
    val kind: LockKind = LockKind.Pin,
    val useFingerprint: Boolean = true,
    val delay: LockDelay = LockDelay.OneMinute,
)

sealed interface PinResult {
    data object Correct : PinResult
    data class Wrong(val triesLeft: Int) : PinResult

    /** Too many wrong tries. The PIN was not even checked. */
    data class Wait(val remaining: Duration) : PinResult
}

/**
 * Decides when the app is locked.
 *
 * The PIN only opens the app on this phone. It is not the key to the database, which is protected
 * by Android Keystore whether or not the lock is on.
 */
class AppLock(
    private val preferences: SharedPreferences,
    /** Keeps counting while the phone sleeps and cannot be changed by the user. */
    private val uptime: () -> Long = SystemClock::elapsedRealtime,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableSettings = MutableStateFlow(
        LockSettings(
            isOn = preferences.contains(HASH) || preferences.getBoolean(PHONE, false),
            kind = if (preferences.getBoolean(PHONE, false)) LockKind.Phone else LockKind.Pin,
            useFingerprint = preferences.getBoolean(FINGERPRINT, true),
            delay = LockDelay.entries.find { it.name == preferences.getString(DELAY, null) } ?: LockDelay.OneMinute,
        ),
    )
    val settings: StateFlow<LockSettings> = mutableSettings.asStateFlow()

    // The app always starts locked, so closing and reopening it is no way around the lock.
    private val mutableIsLocked = MutableStateFlow(settings.value.isOn)
    val isLocked: StateFlow<Boolean> = mutableIsLocked.asStateFlow()

    private var hiddenAt: Long? = null

    fun onHidden() {
        hiddenAt = uptime()
    }

    fun onShown() {
        val since = hiddenAt ?: return
        hiddenAt = null
        val settings = settings.value
        if (settings.isOn && uptime() - since >= settings.delay.duration.toMillis()) mutableIsLocked.value = true
    }

    /** Call only after Android confirmed the user's fingerprint or face, or with [LockKind.Phone] the phone's lock. */
    fun unlockWithFingerprint() {
        forgetWrongTries()
        // Android's own PIN screen can hide the app for a moment. That must not lock it again.
        hiddenAt = null
        mutableIsLocked.value = false
    }

    suspend fun unlock(pin: String): PinResult = check(pin).also {
        if (it == PinResult.Correct) mutableIsLocked.value = false
    }

    /** Checks the PIN without unlocking, for example before turning the lock off. */
    suspend fun check(pin: String): PinResult {
        // With the phone's lock there is no PIN, so none is right.
        if (!preferences.contains(HASH)) return PinResult.Wrong(FREE_PIN_TRIES)
        val remaining = remainingWait()
        if (remaining > Duration.ZERO) return PinResult.Wait(remaining)

        // Counted before checking, so stopping the app at the right moment does not give a free try.
        val tries = preferences.getInt(WRONG_TRIES, 0) + 1
        preferences.edit(commit = true) { putInt(WRONG_TRIES, tries).putLong(LAST_TRY, clock()) }

        val salt = preferences.getString(SALT, null).orEmpty().decode()
        val expected = preferences.getString(HASH, null).orEmpty().decode()
        if (MessageDigest.isEqual(hash(pin, salt), expected)) {
            forgetWrongTries()
            return PinResult.Correct
        }
        val wait = remainingWait()
        return if (wait > Duration.ZERO) PinResult.Wait(wait) else PinResult.Wrong(FREE_PIN_TRIES - tries)
    }

    fun remainingWait(): Duration {
        val wait = waitAfterWrongPins(preferences.getInt(WRONG_TRIES, 0))
        val passed = clock() - preferences.getLong(LAST_TRY, 0)
        // If the clock was set back, the wait starts again instead of ending.
        return if (passed < 0) wait else (wait - Duration.ofMillis(passed)).coerceAtLeast(Duration.ZERO)
    }

    /** Turns the lock on, or replaces the PIN. */
    suspend fun setPin(pin: String) {
        require(isCompletePin(pin)) { "A PIN needs all its digits" }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val hash = hash(pin, salt)
        preferences.edit(commit = true) {
            putString(SALT, salt.encode()).putString(HASH, hash.encode()).remove(WRONG_TRIES).remove(LAST_TRY)
            remove(PHONE)
        }
        mutableSettings.update { it.copy(isOn = true, kind = LockKind.Pin) }
    }

    /** Turns the lock on with the phone's own lock, and forgets the PIN. Call only after Android confirmed the user. */
    fun usePhoneLock() {
        preferences.edit(commit = true) {
            putBoolean(PHONE, true).remove(SALT).remove(HASH).remove(WRONG_TRIES).remove(LAST_TRY)
        }
        mutableSettings.update { it.copy(isOn = true, kind = LockKind.Phone) }
        hiddenAt = null
        mutableIsLocked.value = false
    }

    fun turnOff() {
        preferences.edit(commit = true) {
            remove(PHONE).remove(SALT).remove(HASH).remove(WRONG_TRIES).remove(LAST_TRY)
        }
        mutableSettings.update { it.copy(isOn = false, kind = LockKind.Pin) }
        mutableIsLocked.value = false
    }

    fun setUseFingerprint(use: Boolean) {
        preferences.edit { putBoolean(FINGERPRINT, use) }
        mutableSettings.update { it.copy(useFingerprint = use) }
    }

    fun setDelay(delay: LockDelay) {
        preferences.edit { putString(DELAY, delay.name) }
        mutableSettings.update { it.copy(delay = delay) }
    }

    private fun forgetWrongTries() = preferences.edit(commit = true) { remove(WRONG_TRIES).remove(LAST_TRY) }

    /** Slow on purpose, so a stolen copy of the hash takes real effort to turn back into a PIN. */
    private suspend fun hash(pin: String, salt: ByteArray): ByteArray = withContext(Dispatchers.Default) {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)).encoded
    }

    private fun ByteArray.encode() = Base64.encodeToString(this, Base64.NO_WRAP)
    private fun String.decode() = Base64.decode(this, Base64.NO_WRAP)

    private companion object {
        const val ITERATIONS = 210_000
        const val SALT = "salt"
        const val HASH = "hash"
        const val WRONG_TRIES = "wrong-tries"
        const val LAST_TRY = "last-try"
        const val FINGERPRINT = "fingerprint"
        const val PHONE = "phone"
        const val DELAY = "delay"
    }
}
