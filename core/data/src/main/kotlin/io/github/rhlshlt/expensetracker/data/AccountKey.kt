package io.github.rhlshlt.expensetracker.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.google.crypto.tink.Aead
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.hybrid.HpkeParameters
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The user's own key pair. Everything kept in the cloud is locked with keys that only the private
 * half can open. Group members use the public half to send each other group keys.
 */
internal class AccountKey private constructor(private val handle: KeysetHandle) {

    val publicKey: ByteArray get() = TinkProtoKeysetFormat.serializeKeysetWithoutSecret(handle.publicKeysetHandle)

    /** Locks something, such as the key of a space, so that only this account can open it. */
    fun lock(secret: ByteArray): ByteArray = handle.publicKeysetHandle
        .getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java).encrypt(secret, null)

    fun unlock(locked: ByteArray): ByteArray? = try {
        handle.getPrimitive(RegistryConfiguration.get(), HybridDecrypt::class.java).decrypt(locked, null)
    } catch (_: GeneralSecurityException) {
        null
    }

    /** For keeping on this phone, inside a [KeystoreFile] only. */
    fun toBytes(): ByteArray = TinkProtoKeysetFormat.serializeKeyset(handle, InsecureSecretKeyAccess.get())

    /** The form stored on the server, which cannot be opened without [code]. */
    fun lockedWith(code: RecoveryCode, userId: String): ByteArray =
        TinkProtoKeysetFormat.serializeEncryptedKeyset(handle, lock(code, userId), userId.toByteArray())

    companion object {
        init {
            HybridConfig.register()
        }

        fun create() = AccountKey(
            KeysetHandle.generateNew(
                HpkeParameters.builder()
                    .setVariant(HpkeParameters.Variant.TINK)
                    .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
                    .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
                    .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
                    .build(),
            ),
        )

        /** Locks [secret] for another account, of which only the public half is known. */
        fun lockFor(publicKey: ByteArray, secret: ByteArray): ByteArray = try {
            TinkProtoKeysetFormat.parseKeysetWithoutSecret(publicKey)
                .getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java).encrypt(secret, null)
        } catch (e: GeneralSecurityException) {
            throw AccountException(AccountProblem.Rejected, e)
        }

        /** Whether something can be locked with it. */
        fun isPublicKey(bytes: ByteArray): Boolean = try {
            TinkProtoKeysetFormat.parseKeysetWithoutSecret(bytes).getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java)
            true
        } catch (_: GeneralSecurityException) {
            false
        }

        fun fromBytes(bytes: ByteArray) =
            AccountKey(TinkProtoKeysetFormat.parseKeyset(bytes, InsecureSecretKeyAccess.get()))

        /** Null if [code] does not open it. */
        fun unlock(locked: ByteArray, code: RecoveryCode, userId: String): AccountKey? = try {
            AccountKey(
                TinkProtoKeysetFormat.parseEncryptedKeyset(locked, lock(code, userId), userId.toByteArray()),
            )
        } catch (_: GeneralSecurityException) {
            null
        }

        /** The code holds 128 random bits, so unlike a password it does not need slow hashing. */
        private fun lock(code: RecoveryCode, userId: String): Aead = AesGcmJce(
            Hkdf.computeHkdf(
                "HmacSha256",
                code.bytes(),
                userId.toByteArray(),
                "expense-tracker recovery v1".toByteArray(),
                32,
            ),
        )
    }
}

/** A small file that only this phone can read, because its key never leaves Android Keystore. */
internal class KeystoreFile(file: File, private val alias: String) {

    private val file = AtomicFile(file)

    fun write(contents: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key() ?: newKey()) }
        val stream = file.startWrite()
        try {
            stream.write(cipher.iv + cipher.doFinal(contents))
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    /** Null if there is nothing, or if it can no longer be opened. */
    fun read(): ByteArray? = try {
        if (!file.baseFile.exists()) {
            null
        } else {
            val contents = file.readFully()
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, contents, 0, IV_BYTES))
            }.doFinal(contents, IV_BYTES, contents.size - IV_BYTES)
        }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun delete() = file.delete()

    private fun key(): SecretKey? =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.getKey(alias, null) as SecretKey?

    private fun newKey(): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(alias, purposes)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
