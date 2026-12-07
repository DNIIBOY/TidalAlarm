package com.danielnett.alarm.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** TIDAL login state and the permissions alarms need. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    configured: Boolean,
    loggedIn: Boolean,
    loginError: String?,
    /** The setup items to show; [warnings] are the missing ones. */
    items: List<SetupWarning>,
    warnings: List<SetupWarning>,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onFixWarning: (SetupWarning) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Account & setup") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TIDAL", style = MaterialTheme.typography.titleMedium)
                    when {
                        !configured ->
                            Text("Set tidal.clientid and tidal.redirecturi in local.properties, then rebuild.")
                        loggedIn -> {
                            Text("Logged in. The music picker can show your playlists and favourites.")
                            OutlinedButton(onClick = onLogout) { Text("Log out") }
                        }
                        else -> {
                            Text("Log in to pick from your own playlists and favourites. Searching works without it.")
                            Button(onClick = onLogin) { Text("Log in to TIDAL") }
                        }
                    }
                    loginError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Alarm setup", style = MaterialTheme.typography.titleMedium)
                    items.forEach { item ->
                        SetupRow(item, missing = item in warnings, onFix = { onFixWarning(item) })
                    }
                }
            }
            Text(
                "Alarms play through the TIDAL app with your subscription. While an alarm rings, the " +
                    "music volume follows your alarm volume, so it rings even when the phone is muted. " +
                    "If TIDAL can't start within 20 seconds, the phone's alarm sound plays instead.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SetupRow(item: SetupWarning, missing: Boolean, onFix: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (missing) Icons.Default.Warning else Icons.Default.CheckCircle,
            contentDescription = if (missing) "Missing" else "OK",
            tint = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(item.okTitle.takeUnless { missing } ?: item.title, style = MaterialTheme.typography.bodyLarge)
            if (missing) {
                Text(item.description, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (missing) TextButton(onClick = onFix) { Text(item.action) }
    }
}

/** TIDAL's login page; [onRedirect] receives the redirect that finishes the login. */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(loginUrl: String, redirectUri: String, finishing: Boolean, onRedirect: (Uri) -> Unit, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Log in to TIDAL") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
            if (finishing) {
                CircularProgressIndicator()
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient =
                                object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        if (!request.url.toString().startsWith(redirectUri)) return false
                                        onRedirect(request.url)
                                        return true
                                    }
                                }
                            loadUrl(loginUrl)
                        }
                    },
                )
            }
        }
    }
}
