package io.github.rhlshlt.expensetracker.data

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The few Drive requests the app needs. It may only use its own hidden folder, so it can never see
 * or change any other file the user has there.
 */
internal class GoogleDrive(context: Context) : Drive {

    private val client = Identity.getAuthorizationClient(context)
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun authorize(email: String?): DriveGrant {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
        // Otherwise a phone with several Google accounts could use the wrong one.
        email?.let { request.setAccount(Account(it, "com.google")) }
        val result = try {
            client.authorize(request.build()).await()
        } catch (e: ApiException) {
            throw DriveException(DriveProblem.Rejected, e)
        }
        val question = result.pendingIntent
        val token = result.accessToken
        return when {
            result.hasResolution() && question != null -> DriveGrant.Ask(question)
            token != null -> DriveGrant.Token(token)
            else -> throw DriveException(DriveProblem.Rejected)
        }
    }

    override suspend fun forget(token: String) {
        try {
            client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (e: ApiException) {
            throw DriveException(DriveProblem.Offline, e)
        }
    }

    override suspend fun list(token: String): List<DriveBackup> {
        val query = "spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=100&fields=files(id,name,createdTime)"
        val text = request(token, "GET", "$FILES?$query").decodeToString()
        return json.decodeFromString(FileList.serializer(), text).files.filter { it.name != KEY_FILE }.map {
            DriveBackup(it.id, Instant.parse(it.createdTime))
        }
    }

    override suspend fun readKeyFile(token: String): ByteArray? =
        keyFileIds(token).firstOrNull()?.let { download(token, it) }

    override suspend fun writeKeyFile(token: String, contents: ByteArray) {
        val old = keyFileIds(token)
        upload(token, KEY_FILE, contents)
        // Only once the new one is there, so there is never a moment without one.
        for (id in old) delete(token, id)
    }

    override suspend fun deleteKeyFile(token: String) {
        for (id in keyFileIds(token)) delete(token, id)
    }

    /** Newest first. */
    private suspend fun keyFileIds(token: String): List<String> {
        val query = "spaces=appDataFolder&orderBy=createdTime%20desc&fields=files(id,name,createdTime)" +
            "&q=" + URLEncoder.encode("name = '$KEY_FILE'", "UTF-8")
        val text = request(token, "GET", "$FILES?$query").decodeToString()
        return json.decodeFromString(FileList.serializer(), text).files.filter { it.name == KEY_FILE }.map { it.id }
    }

    override suspend fun upload(token: String, name: String, contents: ByteArray) {
        val boundary = UUID.randomUUID().toString()
        val start = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
            "{\"name\":\"$name\",\"parents\":[\"appDataFolder\"]}\r\n" +
            "--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
        val body = start.toByteArray() + contents + "\r\n--$boundary--".toByteArray()
        request(token, "POST", "$UPLOAD?uploadType=multipart&fields=id", body, "multipart/related; boundary=$boundary")
    }

    override suspend fun download(token: String, id: String): ByteArray = request(token, "GET", "$FILES/$id?alt=media")

    override suspend fun delete(token: String, id: String) {
        request(token, "DELETE", "$FILES/$id")
    }

    private suspend fun request(
        token: String,
        method: String,
        url: String,
        body: ByteArray? = null,
        type: String? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            if (code in 200..299) {
                connection.inputStream.use { it.readBytes() }
            } else {
                throw DriveException(problem(code, connection.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()))
            }
        } catch (e: IOException) {
            throw DriveException(DriveProblem.Offline, e)
        } finally {
            connection.disconnect()
        }
    }

    private fun problem(code: Int, answer: String) = when {
        code == HttpURLConnection.HTTP_UNAUTHORIZED -> DriveProblem.NeedsPermission
        answer.contains("insufficientPermissions") -> DriveProblem.NeedsPermission
        answer.contains("storageQuotaExceeded") -> DriveProblem.DriveFull
        code >= 500 || code == 429 -> DriveProblem.Offline
        else -> DriveProblem.Rejected
    }

    @Serializable
    private data class FileList(val files: List<DriveFile>)

    @Serializable
    private data class DriveFile(val id: String, val createdTime: String, val name: String = "")

    private companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val KEY_FILE = "evenup-account-unlock"
        const val FILES = "https://www.googleapis.com/drive/v3/files"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
        const val TIMEOUT = 30_000
    }
}
