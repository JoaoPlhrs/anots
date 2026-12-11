package app.anots.android.ui.auth

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import app.anots.android.BuildConfig
import app.anots.core.api.ApiClient
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

class NoGoogleAccountException : Exception("no google account")

/** Google ID token + the server nonce it is bound to. */
data class GoogleToken(val idToken: String, val nonce: String)

object GoogleSignIn {
    val configured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    /**
     * Uses Credential Manager ("Sign in with Google"). The server issues a single-use nonce that is
     * embedded in the ID token, so a captured token cannot be replayed.
     * Returns null when the user cancels.
     */
    suspend fun getToken(activity: Activity, api: ApiClient): GoogleToken? {
        val nonce = api.googleNonce().nonce
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).setNonce(nonce).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val result = CredentialManager.create(activity).getCredential(activity, request)
            val cred = result.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleToken(GoogleIdTokenCredential.createFrom(cred.data).idToken, nonce)
            } else {
                null
            }
        } catch (e: GetCredentialCancellationException) {
            null
        } catch (e: NoCredentialException) {
            throw NoGoogleAccountException()
        }
    }
}
