package io.github.rhlshlt.expensetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.TinkProtoKeysetFormat
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountKeyTest {

    private val code = RecoveryCode.create()

    @Test
    fun onlyTheRightCodeAndUserOpenTheKey() {
        val key = AccountKey.create()
        val locked = key.lockedWith(code, USER)

        assertArrayEquals(key.toBytes(), AccountKey.unlock(locked, code, USER)?.toBytes())
        assertNull(AccountKey.unlock(locked, RecoveryCode.create(), USER))
        assertNull("another user's key must not be accepted", AccountKey.unlock(locked, code, "someone else"))
        val damaged = locked.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertNull(AccountKey.unlock(damaged, code, USER))
    }

    @Test
    fun aNewCodeReplacesTheOldOne() {
        val key = AccountKey.create()
        val newCode = RecoveryCode.create()
        val locked = key.lockedWith(newCode, USER)

        assertNull(AccountKey.unlock(locked, code, USER))
        assertArrayEquals(key.publicKey, AccountKey.unlock(locked, newCode, USER)?.publicKey)
    }

    /** This is how group keys will be sent to members. */
    @Test
    fun othersCanLockSomethingThatOnlyTheOwnerOpens() {
        val key = AccountKey.create()
        val sender = TinkProtoKeysetFormat.parseKeysetWithoutSecret(key.publicKey)
        @Suppress("DEPRECATION")
        val locked = sender.getPrimitive(HybridEncrypt::class.java).encrypt("group key".toByteArray(), null)

        val owner = TinkProtoKeysetFormat.parseKeyset(key.toBytes(), InsecureSecretKeyAccess.get())
        @Suppress("DEPRECATION")
        val opened = owner.getPrimitive(HybridDecrypt::class.java).decrypt(locked, null)
        assertArrayEquals("group key".toByteArray(), opened)
    }

    @Test
    fun filesAreUnreadableAndSurviveReopening() {
        val path = File(InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir, "box-test")
        fun box() = KeystoreFile(path, "box-test")
        try {
            assertNull(box().read())
            box().write("secret session".toByteArray())
            box().write("newer session".toByteArray())

            assertArrayEquals("newer session".toByteArray(), box().read())
            assertFalse(path.readBytes().toString(Charsets.ISO_8859_1).contains("session"))

            path.writeBytes(ByteArray(40))
            assertNull("a damaged file counts as missing", box().read())
        } finally {
            box().delete()
        }
        assertNotNull(path)
    }

    private companion object {
        const val USER = "7d0c1f6e-0000-4000-8000-000000000001"
    }
}
