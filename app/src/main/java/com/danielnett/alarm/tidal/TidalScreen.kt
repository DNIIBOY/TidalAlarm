package com.danielnett.alarm.tidal

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.danielnett.alarm.BuildConfig
import com.tidal.sdk.player.common.model.AssetPresentation
import com.tidal.sdk.player.playbackengine.model.PlaybackContext
import com.tidal.sdk.player.playbackengine.model.PlaybackState
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
fun TidalScreen(
    state: TidalUiState,
    onLoginRedirect: (Uri) -> Unit,
    onPlay: (trackId: String) -> Unit,
    onPause: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        TidalUiState.NotConfigured ->
            Text(
                "Set tidal.clientid and tidal.redirecturi in local.properties, then rebuild.",
                modifier.padding(16.dp),
            )
        TidalUiState.Connecting ->
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        is TidalUiState.LoginRequired ->
            Column(modifier.fillMaxSize()) {
                state.error?.let {
                    Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                }
                // A new URL carries a new PKCE verifier, so it must load in a fresh WebView.
                key(state.loginUrl) { LoginWebView(state.loginUrl, onLoginRedirect) }
            }
        is TidalUiState.Ready -> PlayerControls(state, onPlay, onPause, onLogout, modifier)
    }
}

@Composable
private fun PlayerControls(
    state: TidalUiState.Ready,
    onPlay: (trackId: String) -> Unit,
    onPause: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var trackId by rememberSaveable { mutableStateOf("") }
    Column(
        modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = trackId,
            onValueChange = { trackId = it },
            label = { Text("TIDAL track ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onPlay(trackId) }, enabled = trackId.isNotBlank()) { Text("Play") }
            Button(onClick = onPause, enabled = state.playbackState == PlaybackState.PLAYING) {
                Text("Pause")
            }
            OutlinedButton(onClick = onLogout) { Text("Log out") }
        }
        Text("State: ${state.playbackState}")
        state.nowPlaying?.let { Text(describe(it)) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        HorizontalDivider()
        TidalAppAlarm(trackId)
    }
}

/** Full-length playback via the TIDAL app, now or as an alarm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TidalAppAlarm(trackId: String) {
    val context = LocalContext.current
    // Shows the "Alarm playing" notification with its Stop button; the alarm works without it.
    val notificationPermission = rememberLauncherForActivityResult(RequestPermission()) {}
    val now = LocalTime.now()
    val time = rememberTimePickerState(now.hour, now.minute, is24Hour = true)
    var nextAlarm by remember { mutableStateOf(TidalApp.nextAlarmMillis(context)) }
    var error by remember { mutableStateOf<String?>(null) }

    Text("TIDAL app (full length)", style = MaterialTheme.typography.titleMedium)
    Button(
        onClick = { error = if (TidalApp.play(context, trackId)) null else "TIDAL app is not installed" },
        enabled = trackId.isNotBlank(),
    ) {
        Text("Play in TIDAL now")
    }
    TimeInput(time)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (!TidalApp.canOpenFromBackground(context)) {
                    error = "Allow \"Display over other apps\" so the alarm can open TIDAL, then set it again"
                    context.startActivity(TidalApp.backgroundPermissionIntent(context))
                    return@Button
                }
                TidalApp.setAlarm(context, trackId, nextOccurrence(LocalTime.of(time.hour, time.minute)))
                nextAlarm = TidalApp.nextAlarmMillis(context)
                error = null
            },
            enabled = trackId.isNotBlank(),
        ) {
            Text("Set alarm")
        }
        OutlinedButton(
            onClick = {
                TidalApp.cancelAlarm(context)
                nextAlarm = TidalApp.nextAlarmMillis(context)
            },
            enabled = nextAlarm != null,
        ) {
            Text("Cancel alarm")
        }
    }
    Text(
        nextAlarm?.let {
            "Alarm: " + Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("EEE HH:mm"))
        } ?: "No alarm set"
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

/** Epoch millis of the next time the clock shows [time]: today if still ahead, else tomorrow. */
private fun nextOccurrence(time: LocalTime): Long {
    val now = ZonedDateTime.now()
    val today = now.with(time).withSecond(0).withNano(0)
    return (if (today.isAfter(now)) today else today.plusDays(1)).toInstant().toEpochMilli()
}

private fun describe(context: PlaybackContext): String {
    val length = "%.0fs".format(context.duration)
    return when (context.assetPresentation) {
        AssetPresentation.FULL -> "Track ${context.productId}: full length ($length)"
        AssetPresentation.PREVIEW -> {
            val reason = (context as? PlaybackContext.Track)?.previewReason
            "Track ${context.productId}: PREVIEW only ($length), reason: ${reason ?: "unknown"}"
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(loginUrl: String, onLoginRedirect: (Uri) -> Unit) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            if (!request.url.toString().startsWith(BuildConfig.TIDAL_REDIRECT_URI)) {
                                return false
                            }
                            onLoginRedirect(request.url)
                            return true
                        }
                    }
                loadUrl(loginUrl)
            }
        },
    )
}
