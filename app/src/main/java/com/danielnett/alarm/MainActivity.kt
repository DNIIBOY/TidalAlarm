package com.danielnett.alarm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.danielnett.alarm.tidal.TidalScreen
import com.danielnett.alarm.tidal.TidalViewModel
import com.danielnett.alarm.ui.theme.AlarmTheme

class MainActivity : ComponentActivity() {
    private val tidal: TidalViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AlarmTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    val state by tidal.uiState.collectAsState()
                    TidalScreen(
                        state = state,
                        onLoginRedirect = tidal::onLoginRedirect,
                        onPlay = tidal::play,
                        onPause = tidal::pause,
                        onLogout = tidal::logout,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}