package io.github.rhlshlt.expensetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Adding a phone: what the QR code carries, and the key that travels locked to it. */
@RunWith(AndroidJUnit4::class)
class TransferCodeTest {

    @Test
    fun `the code carries only the transfer and a public key, and the account key arrives intact`() {
        val account = AccountKey.create()
        val oneTime = AccountKey.create()
        val id = "00000000-0000-4000-8000-000000000201"

        val text = TransferCode(id, oneTime.publicKey).toText()
        val read = checkNotNull(TransferCode.parse(text))
        assertEquals(id, read.id)
        assertArrayEquals(oneTime.publicKey, read.publicKey)

        // The old phone locks its key for the one-time key; only the new phone can open it.
        val locked = AccountKey.lockFor(read.publicKey, account.toBytes())
        assertNull("another key cannot open it", AccountKey.create().unlock(locked))
        val arrived = AccountKey.fromBytes(checkNotNull(oneTime.unlock(locked)))
        assertArrayEquals(account.publicKey, arrived.publicKey)
    }

    @Test
    fun `other text is not taken for a code`() {
        for (text in listOf("", "https://rhlshlt.github.io/join/#abc", "evenup-phone:123.abc", "evenup-phone:${"0".repeat(32)}.short")) {
            assertNull(text, TransferCode.parse(text))
        }
    }
}
