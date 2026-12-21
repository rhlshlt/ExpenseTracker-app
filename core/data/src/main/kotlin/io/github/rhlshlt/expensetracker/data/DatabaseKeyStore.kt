package io.github.rhlshlt.expensetracker.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The database exists but its key cannot be opened, so the data on this phone is unreadable.
 *
 * This is reported instead of silently starting an empty database. The data may still be
 * restored from backup, and only the user should decide to give up on it.
 */
class DatabaseKeyLostException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Keeps the random 256-bit key that encrypts the database.
 *
 * The key is stored in a file, itself encrypted by a second key that lives in Android Keystore
 * and can never leave this phone. A copy of the app's files is therefore useless elsewhere.
 */
internal class DatabaseKeyStore(
    private val keyFile: File,
    private val databaseFile: File,
    private val keystoreAlias: String = "database-key-v1",
) {
    constructor(context: Context, databaseName: String) : this(
        // Files in this folder are never included in Android's own backups.
        keyFile = File(context.noBackupFilesDir, "database.key"),
        databaseFile = context.getDatabasePath(databaseName),
    )

    fun getOrCreate(): ByteArray = when {
        keyFile.exists() -> read()
        databaseFile.exists() -> throw DatabaseKeyLostException("The key file is missing")
        else -> create()
    }

    private fun create(): ByteArray {
        val databaseKey = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, newKeystoreKey()) }
        val contents = cipher.iv + cipher.doFinal(databaseKey)

        // AtomicFile leaves either the complete file or nothing if the phone dies mid-write.
        val file = AtomicFile(keyFile)
        val stream = file.startWrite()
        try {
            stream.write(contents)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        return databaseKey
    }

    private fun read(): ByteArray {
        val contents = AtomicFile(keyFile).readFully()
        try {
            val keystoreKey = keystore().getKey(keystoreAlias, null) as SecretKey?
                ?: throw DatabaseKeyLostException("The Keystore key is missing")
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, keystoreKey, GCMParameterSpec(TAG_BITS, contents, 0, IV_BYTES))
            }
            return cipher.doFinal(contents, IV_BYTES, contents.size - IV_BYTES)
        } catch (e: GeneralSecurityException) {
            throw DatabaseKeyLostException("The key file cannot be opened", e)
        } catch (e: IllegalArgumentException) {
            throw DatabaseKeyLostException("The key file is damaged", e)
        }
    }

    private fun newKeystoreKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            keystoreAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(KEY_BYTES * 8)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private fun keystore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
