package com.danielnett.alarm.tidal

import android.content.Context
import android.net.Uri
import android.util.Log
import com.danielnett.alarm.BuildConfig
import com.tidal.sdk.auth.TidalAuth
import com.tidal.sdk.auth.model.AuthConfig
import com.tidal.sdk.auth.model.AuthResult
import com.tidal.sdk.auth.model.CredentialsUpdatedMessage
import com.tidal.sdk.auth.model.LoginConfig
import com.tidal.sdk.auth.model.QueryParameter
import com.tidal.sdk.common.NetworkError
import com.tidal.sdk.common.RetryableError
import com.tidal.sdk.common.TidalError
import com.tidal.sdk.common.TidalMessage
import com.tidal.sdk.common.UnexpectedError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The TIDAL login (Authorization Code Flow, TIDAL's login page in a WebView). Gives
 * [TidalCatalog] its token: the user's when logged in, otherwise the app's own client token,
 * which can search but not read the user's playlists and favourites.
 */
class TidalAccount private constructor(context: Context) {
    private val auth: TidalAuth? =
        if (BuildConfig.TIDAL_CLIENT_ID.isBlank() || BuildConfig.TIDAL_REDIRECT_URI.isBlank()) {
            null
        } else {
            TidalAuth.getInstance(
                AuthConfig(
                    clientId = BuildConfig.TIDAL_CLIENT_ID,
                    clientSecret = BuildConfig.TIDAL_CLIENT_SECRET.ifBlank { null },
                    credentialsKey = CREDENTIALS_KEY,
                    scopes = BuildConfig.TIDAL_SCOPES.split(' ').filter { it.isNotBlank() }.toSet(),
                ),
                context,
            )
        }

    private val _loggedIn = MutableStateFlow(auth?.credentialsProvider?.isUserLoggedIn() == true)

    /** `tidal.clientid` and `tidal.redirecturi` are set in local.properties. */
    val isConfigured: Boolean = auth != null
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()
    val redirectUri: String = BuildConfig.TIDAL_REDIRECT_URI

    init {
        auth?.let { auth ->
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                auth.credentialsProvider.bus.collect { message ->
                    if (message is CredentialsUpdatedMessage) {
                        _loggedIn.value = message.credentials?.userId != null
                    }
                }
            }
        }
    }

    /**
     * A login page URL. Each one carries a fresh PKCE verifier that replaces the previous one, so
     * only the latest URL can finish a login.
     */
    fun loginUrl(): String =
        requireNotNull(auth)
            .auth
            .initializeLogin(
                redirectUri,
                // The TIDAL login page needs to know it runs inside an Android app.
                LoginConfig(customParams = setOf(QueryParameter("appMode", "android"))),
            )
            .toString()

    /**
     * Finishes the login once the WebView reaches [redirectUri].
     *
     * @return null on success, else a message for the user.
     */
    suspend fun finishLogin(redirect: Uri): String? {
        val auth = auth ?: return "TIDAL is not configured"
        redirect.getQueryParameter("error")?.let { return redirect.getQueryParameter("error_description") ?: it }
        // auth 0.10.1 takes the whole redirect URI and sends its base back as redirect_uri; newer
        // releases take only the query instead.
        return when (val result = withContext(Dispatchers.IO) { auth.auth.finalizeLogin(redirect.toString()) }) {
            is AuthResult.Success -> {
                _loggedIn.value = auth.credentialsProvider.isUserLoggedIn()
                null
            }
            is AuthResult.Failure -> {
                Log.w(TAG, "Login failed: ${describe(result.message)}", (result.message as? UnexpectedError)?.throwable)
                "Login failed: ${describe(result.message)}"
            }
        }
    }

    suspend fun logout() {
        withContext(Dispatchers.IO) { auth?.auth?.logout() }
        _loggedIn.value = false
    }

    /** A bearer token for the TIDAL API, or null when TIDAL is not configured or unreachable. */
    suspend fun token(): String? =
        withContext(Dispatchers.IO) { auth?.credentialsProvider?.getCredentials()?.successData?.token }

    companion object {
        private const val TAG = "TidalAccount"
        private const val CREDENTIALS_KEY = "com.danielnett.alarm.tidal"

        @Volatile private var instance: TidalAccount? = null

        fun get(context: Context): TidalAccount =
            instance ?: synchronized(this) {
                instance ?: TidalAccount(context.applicationContext).also { instance = it }
            }
    }
}

/** The SDK's error classes have no useful toString, so spell out what they carry. */
private fun describe(message: TidalMessage?): String =
    when (message) {
        is UnexpectedError -> "HTTP ${message.code}, sub_status ${message.subStatus}"
        is RetryableError -> "TIDAL server error HTTP ${message.code}"
        is NetworkError -> "network error: ${message.throwable?.message}"
        is TidalError -> "${message::class.simpleName} ${message.code}"
        else -> message.toString()
    }
