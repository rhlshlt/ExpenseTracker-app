package io.github.rhlshlt.expensetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveKeyTest {

    private val drive = KeyOnlyDrive()
    private val driveKey = DriveKey(drive)

    @Test
    fun `the hidden code comes back for the same account only`() = runBlocking {
        val code = RecoveryCode.create()
        driveKey.save("token", "user-1", code)

        assertEquals(code, driveKey.read("token", "user-1"))
        assertNull("a file from a deleted account opens nothing", driveKey.read("token", "user-2"))
    }

    @Test
    fun `the hidden code opens the key the server keeps, and nothing else does`() = runBlocking {
        val key = AccountKey.create()
        val hidden = RecoveryCode.create()
        val onServer = key.lockedWith(hidden, "user-1")
        driveKey.save("token", "user-1", hidden)

        val opened = AccountKey.unlock(onServer, checkNotNull(driveKey.read("token", "user-1")), "user-1")
        assertNotNull(opened)
        assertEquals(key.publicKey.toList(), opened!!.publicKey.toList())
        assertNull("the old recovery code no longer opens it", AccountKey.unlock(onServer, RecoveryCode.create(), "user-1"))
    }

    @Test
    fun `no file, a damaged file or a removed one gives nothing`() = runBlocking {
        assertNull(driveKey.read("token", "user-1"))

        drive.contents = "not json".toByteArray()
        assertNull(driveKey.read("token", "user-1"))

        driveKey.save("token", "user-1", RecoveryCode.create())
        driveKey.delete("token")
        assertNull(driveKey.read("token", "user-1"))
    }

    @Test
    fun `the file holds only the hidden code, never the key`() = runBlocking {
        val key = AccountKey.create()
        val hidden = RecoveryCode.create()
        driveKey.save("token", "user-1", hidden)

        val text = checkNotNull(drive.contents).decodeToString()
        assertEquals(true, text.contains(hidden.text))
        assertEquals(false, text.contains(key.toBytes().toHex()))
    }

    private class KeyOnlyDrive : Drive {
        var contents: ByteArray? = null

        override suspend fun readKeyFile(token: String) = contents
        override suspend fun writeKeyFile(token: String, contents: ByteArray) {
            this.contents = contents
        }
        override suspend fun deleteKeyFile(token: String) {
            contents = null
        }

        override suspend fun authorize(email: String?): DriveGrant = DriveGrant.Token("token")
        override suspend fun forget(token: String) = Unit
        override suspend fun list(token: String): List<DriveBackup> = emptyList()
        override suspend fun upload(token: String, name: String, contents: ByteArray) = Unit
        override suspend fun download(token: String, id: String): ByteArray = ByteArray(0)
        override suspend fun delete(token: String, id: String) = Unit
    }
}
