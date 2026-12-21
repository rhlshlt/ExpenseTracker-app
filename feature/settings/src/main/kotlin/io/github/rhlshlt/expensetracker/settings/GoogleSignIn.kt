package io.github.rhlshlt.expensetracker.settings

import android.app.Activity
import android.util.Base64
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.security.SecureRandom

sealed interface GoogleResult {
    /** [nonce] was made for this attempt, so a stolen token cannot be used again. */
    data class Token(val idToken: String, val nonce: String) : GoogleResult
    data object Cancelled : GoogleResult
    data object Failed : GoogleResult
}

/** The public ID of this app's server at Google. */
private const val SERVER_CLIENT_ID = "1086655899569-a1qlfpt3a6u3tdgq9u7slhbc0ptccsit.apps.googleusercontent.com"

/** Shows Android's own account chooser. The app never sees a password. */
suspend fun askGoogle(activity: Activity): GoogleResult {
    val nonce = Base64.encodeToString(
        ByteArray(32).also(SecureRandom()::nextBytes),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
    )
    val hashedNonce = MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray())
        .joinToString("") { "%02x".format(it) }
    val option = GetSignInWithGoogleOption.Builder(SERVER_CLIENT_ID).setNonce(hashedNonce).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    return try {
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            GoogleResult.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken, nonce)
        } else {
            GoogleResult.Failed
        }
    } catch (_: GetCredentialCancellationException) {
        GoogleResult.Cancelled
    } catch (_: NoCredentialException) {
        GoogleResult.Failed // no Google account on this phone; the message says to check that
    } catch (_: GetCredentialException) {
        GoogleResult.Failed
    }
}
