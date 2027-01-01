package io.github.rhlshlt.expensetracker

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Looks once a day whether the website has a newer version, because without the Play Store nobody
 * else tells the user. The app never downloads or installs anything itself.
 */
class AppUpdates(
    private val preferences: SharedPreferences,
    /** Null turns this off: the test version is not on the website, and the Play Store updates its own. */
    private val installed: String?,
    private val fetch: suspend () -> String? = ::latestVersion,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val mutableNewVersion = MutableStateFlow(newer())

    /** The version the user could install, or null. */
    val newVersion: StateFlow<String?> = mutableNewVersion.asStateFlow()

    suspend fun check() = mutex.withLock {
        if (installed == null) return@withLock
        // Outside the range also if the phone's clock was set back.
        if (now() - preferences.getLong(CHECKED_AT, 0) !in 0 until DAY) {
            val latest = fetch()?.trim()
            // Anything else, such as the error page of a public Wi-Fi, is not a version.
            if (numbers(latest) != null) preferences.edit { putString(LATEST, latest).putLong(CHECKED_AT, now()) }
        }
        mutableNewVersion.value = newer()
    }

    /** Hides the notice for a few days. */
    fun later() {
        preferences.edit { putLong(HIDDEN_AT, now()) }
        mutableNewVersion.value = null
    }

    private fun newer(): String? {
        if (now() - preferences.getLong(HIDDEN_AT, 0) in 0 until PAUSE) return null
        val latest = preferences.getString(LATEST, null)
        val there = numbers(latest) ?: return null
        val here = numbers(installed) ?: return null
        val difference = there.zip(here) { a, b -> a.compareTo(b) }.firstOrNull { it != 0 } ?: 0
        return latest.takeIf { difference > 0 }
    }

    /** "1.10.2" as numbers, so that it counts as newer than "1.9.0". */
    private fun numbers(version: String?): List<Int>? =
        version?.takeIf(VERSION::matches)?.split('.')?.map(String::toInt)

    private companion object {
        val VERSION = Regex("""[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}""")
        val DAY = TimeUnit.DAYS.toMillis(1)
        val PAUSE = TimeUnit.DAYS.toMillis(3)
        const val LATEST = "latest"
        const val CHECKED_AT = "checked-at"
        const val HIDDEN_AT = "hidden-at"
    }
}

/** What the website says, or null if it cannot be reached. The request says nothing about the user or the phone. */
private suspend fun latestVersion(): String? = withContext(Dispatchers.IO) {
    val connection = URL("https://rhlshlt.github.io/version.txt").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = TIMEOUT
        connection.readTimeout = TIMEOUT
        connection.instanceFollowRedirects = false
        // Android would otherwise send the model of the phone.
        connection.setRequestProperty("User-Agent", "HisaabSaathi")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
        val text = CharArray(MAX_LENGTH)
        val length = connection.inputStream.bufferedReader().use { it.read(text) }
        if (length > 0) String(text, 0, length) else null
    } catch (_: IOException) {
        null // offline: next time
    } finally {
        connection.disconnect()
    }
}

private const val TIMEOUT = 10_000
private const val MAX_LENGTH = 40

@Composable
internal fun UpdateNotice(version: String, onLater: () -> Unit) {
    val context = LocalContext.current
    val page = stringResource(R.string.update_page)
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(colors.secondaryContainer, colors.onSecondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.update_title, version), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.update_details),
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) }
                Button(onClick = { openPage(context, page) }) { Text(stringResource(R.string.update_open)) }
            }
        }
    }
}

internal fun openPage(context: Context, page: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
    } catch (_: ActivityNotFoundException) {
        // A phone without any browser cannot download the app either.
    }
}
