package com.example.expensesplitter

import android.app.Activity
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

class AuthException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Asks the user (once) for permission to read and edit their Google Sheets,
 * then hands out OAuth access tokens. After consent has been granted, Play
 * services returns a fresh token silently on every call.
 *
 * Must be created in Activity.onCreate (it registers an activity-result launcher).
 */
class GoogleAuthorizer(activity: ComponentActivity) {

    private val client = Identity.getAuthorizationClient(activity)
    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SHEETS_SCOPE), Scope(DRIVE_METADATA_SCOPE)))
        .build()

    private var pending: CompletableDeferred<String>? = null

    // Several sheets can be checked at once (e.g. re-validating every connected sheet
    // on launch), but there is only one activity-result launcher/pending slot, so only
    // one authorization request may be in flight at a time.
    private val mutex = Mutex()

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val deferred = pending ?: return@registerForActivityResult
        pending = null
        if (result.resultCode != Activity.RESULT_OK) {
            // The result intent usually carries the real Status (e.g. 10 DEVELOPER_ERROR when
            // the OAuth client / SHA-1 doesn't match, 16 CANCELED when the user backed out).
            val reason = runCatching { client.getAuthorizationResultFromIntent(result.data) }
                .exceptionOrNull()
                ?.let { e ->
                    val code = (e as? ApiException)?.statusCode
                    val name = code?.let { CommonStatusCodes.getStatusCodeString(it) }
                    listOfNotNull(name?.let { "$it ($code)" }, e.message).joinToString(": ")
                }
                ?: "resultCode=${result.resultCode}"
            Log.w(TAG, "Authorization not granted: $reason")
            deferred.completeExceptionally(
                AuthException("Permission to access Google Sheets was not granted [$reason].")
            )
            return@registerForActivityResult
        }
        try {
            val token = client.getAuthorizationResultFromIntent(result.data).accessToken
            if (token != null) deferred.complete(token)
            else deferred.completeExceptionally(AuthException("Google returned no access token."))
        } catch (e: Exception) {
            deferred.completeExceptionally(AuthException(e.message ?: "Authorization failed.", e))
        }
    }

    /** Returns a valid access token, showing the account/consent screen if needed. */
    suspend fun accessToken(): String = mutex.withLock {
        val result = client.authorize(request).await()
        if (!result.hasResolution()) {
            return@withLock result.accessToken ?: throw AuthException("Google returned no access token.")
        }
        val intentSender = result.pendingIntent?.intentSender
            ?: throw AuthException("Cannot show the Google permission screen.")
        val deferred = CompletableDeferred<String>()
        pending = deferred
        launcher.launch(IntentSenderRequest.Builder(intentSender).build())
        deferred.await()
    }

    /** Called when the activity goes away so a waiting request doesn't hang forever. */
    fun dispose() {
        pending?.completeExceptionally(AuthException("Authorization was interrupted. Please retry."))
        pending = null
    }

    companion object {
        private const val TAG = "GoogleAuthorizer"
        const val SHEETS_SCOPE = "https://www.googleapis.com/auth/spreadsheets"
        /** Read-only file metadata (name, sharing capabilities) for any file the
         * account can see — used to check access to a sheet without reading its data. */
        const val DRIVE_METADATA_SCOPE = "https://www.googleapis.com/auth/drive.metadata.readonly"
    }
}
