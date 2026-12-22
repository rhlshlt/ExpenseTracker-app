package io.github.rhlshlt.expensetracker.data

import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * A recovery code that nobody sees, kept in the user's own Google Drive, in the app's hidden folder.
 * Alone it opens nothing; with the key the server keeps locked by it, it opens the account key. So
 * the Google account is all a new phone needs (docs/v2/14-key-in-google-drive.md).
 */
internal class DriveKey(private val drive: Drive) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun save(token: String, userId: String, code: RecoveryCode) {
        drive.writeKeyFile(token, json.encodeToString(KeyFile.serializer(), KeyFile(VERSION, userId, code.text)).toByteArray())
    }

    /** Null without a file, or with one for another account, such as one deleted before. */
    suspend fun read(token: String, userId: String): RecoveryCode? {
        val bytes = drive.readKeyFile(token) ?: return null
        val file = try {
            json.decodeFromString(KeyFile.serializer(), bytes.decodeToString())
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        return if (file.user == userId) RecoveryCode.parse(file.code) else null
    }

    suspend fun delete(token: String) = drive.deleteKeyFile(token)

    @Serializable
    private data class KeyFile(val v: Int, val user: String, val code: String)

    private companion object {
        const val VERSION = 1
    }
}
