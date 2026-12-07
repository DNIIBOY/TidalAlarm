package com.danielnett.alarm.tidal

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import com.tidal.sdk.eventproducer.EventProducer
import com.tidal.sdk.eventproducer.model.EventsConfig
import com.tidal.sdk.player.Player
import com.tidal.sdk.player.common.model.MediaProduct
import com.tidal.sdk.player.common.model.ProductType
import com.tidal.sdk.player.playbackengine.model.Event
import com.tidal.sdk.player.playbackengine.model.PlaybackContext
import com.tidal.sdk.player.playbackengine.model.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface TidalUiState {
    /** `tidal.clientid` or `tidal.redirecturi` is missing from local.properties. */
    data object NotConfigured : TidalUiState

    data class LoginRequired(val loginUrl: String, val error: String? = null) : TidalUiState

    data object Connecting : TidalUiState

    data class Ready(
        val playbackState: PlaybackState = PlaybackState.IDLE,
        val nowPlaying: PlaybackContext? = null,
        val error: String? = null,
    ) : TidalUiState
}

/**
 * Logs the user in with the Authorization Code Flow (TIDAL login page in a WebView) and plays
 * tracks through the TIDAL player. Full-length playback needs a user token: with only client
 * credentials the player falls back to 30-second previews.
 *
 * State transitions run on the main thread. [showLogin] relies on that: every login URL gets a
 * fresh PKCE verifier that replaces the previous one, so only the latest URL can finish a login.
 */
class TidalViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow<TidalUiState>(TidalUiState.NotConfigured)
    val uiState: StateFlow<TidalUiState> = _uiState.asStateFlow()

    private val tidalAuth: TidalAuth? =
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
                application,
            )
        }

    private var player: Player? = null
    private var playerEventsJob: Job? = null

    init {
        tidalAuth?.let { auth ->
            viewModelScope.launch {
                // Emitted with null credentials when the session ends (logout, revoked token).
                auth.credentialsProvider.bus.collect { message ->
                    if (
                        message is CredentialsUpdatedMessage &&
                            message.credentials == null &&
                            _uiState.value !is TidalUiState.LoginRequired
                    ) {
                        releaseSharedPlayer()
                        showLogin()
                    }
                }
            }
            if (auth.credentialsProvider.isUserLoggedIn()) {
                viewModelScope.launch { connect(auth) }
            } else {
                showLogin()
            }
        }
    }

    /** Called by the login WebView once TIDAL redirects to [BuildConfig.TIDAL_REDIRECT_URI]. */
    fun onLoginRedirect(uri: Uri) {
        val auth = tidalAuth ?: return
        uri.getQueryParameter("error")?.let { error ->
            showLogin(uri.getQueryParameter("error_description") ?: error)
            return
        }
        _uiState.value = TidalUiState.Connecting
        viewModelScope.launch {
            // auth 0.10.1 (the version the player pulls in) takes the whole redirect URI and sends
            // its base back as redirect_uri; newer auth releases take only the query instead.
            val result = withContext(Dispatchers.IO) { auth.auth.finalizeLogin(uri.toString()) }
            when (result) {
                is AuthResult.Success -> connect(auth)
                is AuthResult.Failure -> {
                    val error = describe(result.message)
                    Log.w(TAG, "finalizeLogin failed: $error", (result.message as? UnexpectedError)?.throwable)
                    showLogin("Login failed: $error")
                }
            }
        }
    }

    fun play(trackId: String) {
        val engine = player?.playbackEngine ?: return
        viewModelScope.launch(Dispatchers.IO) {
            engine.load(MediaProduct(ProductType.TRACK, trackId.trim()))
            engine.play()
        }
    }

    fun pause() {
        val engine = player?.playbackEngine ?: return
        viewModelScope.launch(Dispatchers.IO) { engine.pause() }
    }

    /** The credentials bus then reports the ended session, which brings the login back. */
    fun logout() {
        val auth = tidalAuth ?: return
        viewModelScope.launch(Dispatchers.IO) { auth.auth.logout() }
    }

    private suspend fun connect(auth: TidalAuth) {
        _uiState.value = TidalUiState.Connecting
        // Refreshes the stored user token if needed; no user behind it means we need a new login.
        val credentials = withContext(Dispatchers.IO) { auth.credentialsProvider.getCredentials() }
        if (credentials.successData?.userId == null) {
            showLogin("Session expired, please log in again")
            return
        }
        val newPlayer =
            playerMutex.withLock {
                sharedPlayer ?: withContext(Dispatchers.IO) { createPlayer(auth) }.also { sharedPlayer = it }
            }
        player = newPlayer
        playerEventsJob =
            viewModelScope.launch { newPlayer.playbackEngine.events.collect(::onPlayerEvent) }
        _uiState.value = TidalUiState.Ready()
    }

    private fun createPlayer(auth: TidalAuth): Player {
        val application = getApplication<Application>()
        val eventSender =
            EventProducer.getInstance(
                    credentialsProvider = auth.credentialsProvider,
                    config =
                        EventsConfig(
                            maxDiskUsageBytes = EVENTS_MAX_DISK_BYTES,
                            blockedConsentCategories = emptySet(),
                            appVersion = BuildConfig.VERSION_NAME,
                        ),
                    context = application,
                    coroutineScope = eventProducerScope,
                )
                .eventSender
        return Player(
            application = application,
            credentialsProvider = auth.credentialsProvider,
            eventSender = eventSender,
            isDebuggable = BuildConfig.DEBUG,
            version = BuildConfig.VERSION_NAME,
        )
    }

    private fun onPlayerEvent(event: Event) {
        Log.d(TAG, "Player event: $event")
        _uiState.update { state ->
            if (state !is TidalUiState.Ready) return@update state
            when (event) {
                is Event.PlaybackStateChange -> state.copy(playbackState = event.playbackState)
                is Event.MediaProductTransition ->
                    state.copy(nowPlaying = event.playbackContext, error = null)
                is Event.PlaybackQualityChanged -> state.copy(nowPlaying = event.playbackContext)
                is Event.MediaProductEnded -> state.copy(nowPlaying = null)
                is Event.Error -> state.copy(error = "${event::class.simpleName} (${event.errorCode})")
                is Event.StreamingPrivilegesRevoked ->
                    state.copy(error = "Playback taken over by ${event.privilegedClientDisplayName}")
                else -> state
            }
        }
    }

    private fun showLogin(error: String? = null) {
        val loginUrl =
            requireNotNull(tidalAuth)
                .auth
                .initializeLogin(
                    BuildConfig.TIDAL_REDIRECT_URI,
                    // The TIDAL login page needs to know it runs inside an Android app.
                    LoginConfig(customParams = setOf(QueryParameter("appMode", "android"))),
                )
        _uiState.value = TidalUiState.LoginRequired(loginUrl.toString(), error)
    }

    /** The session ended, and the shared player belongs to it. */
    private fun releaseSharedPlayer() {
        playerEventsJob?.cancel()
        playerEventsJob = null
        player = null
        sharedPlayer?.release()
        sharedPlayer = null
    }

    override fun onCleared() {
        // Every screen in the process shares the player, so it outlives this one.
        playerEventsJob?.cancel()
    }

    private companion object {
        const val TAG = "TidalViewModel"
        const val CREDENTIALS_KEY = "com.danielnett.alarm.tidal"
        const val EVENTS_MAX_DISK_BYTES = 1_000_000

        // EventProducer is a process-wide singleton, so it gets a process-wide scope.
        val eventProducerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // The SDK allows one Player per process (each owns the same disk cache folder), so every
        // screen shares this one. A second app window used to create another and crash.
        val playerMutex = Mutex()
        var sharedPlayer: Player? = null
    }
}

/** The SDK's error classes have no useful toString, so spell out what they carry. */
private fun describe(message: TidalMessage?): String =
    when (message) {
        is UnexpectedError ->
            "HTTP ${message.code}, sub_status ${message.subStatus}, ${message.throwable?.message}"
        is RetryableError -> "TIDAL server error HTTP ${message.code}, sub_status ${message.subStatus}"
        is NetworkError -> "network error ${message.code}: ${message.throwable?.message}"
        is TidalError -> "${message::class.simpleName} ${message.code}"
        else -> message.toString()
    }
