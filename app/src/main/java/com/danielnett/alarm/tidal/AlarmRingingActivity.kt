package com.danielnett.alarm.tidal

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.danielnett.alarm.tidal.AlarmVolumeService.AlarmStatus
import com.danielnett.alarm.ui.theme.AlarmTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen alarm page, shown over the lock screen as soon as the alarm fires, keeping the
 * screen on while it rings. Closes itself when the alarm ends, whether from here, the
 * notification, or pausing elsewhere.
 */
class AlarmRingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lifecycleScope.launch {
            AlarmVolumeService.status.first { it == AlarmStatus.OFF }
            finish()
        }
        setContent {
            val status by AlarmVolumeService.status.collectAsState()
            AlarmTheme(darkTheme = true) {
                RingingScreen(
                    status = status,
                    onSnooze = {
                        intent.getStringExtra(EXTRA_TRACK_ID)?.let {
                            TidalApp.setAlarm(this, it, System.currentTimeMillis() + SNOOZE_MS)
                        }
                        AlarmVolumeService.stop(this)
                    },
                    onStop = { AlarmVolumeService.stop(this) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        inFront = true
    }

    override fun onPause() {
        inFront = false
        super.onPause()
    }

    companion object {
        const val EXTRA_TRACK_ID = "trackId"
        const val SNOOZE_MINUTES = 9
        private const val SNOOZE_MS = SNOOZE_MINUTES * 60_000L

        /** Whether the page is in front; [AlarmVolumeService] brings it back while it is needed. */
        @Volatile var inFront = false
            private set
    }
}

@Composable
private fun RingingScreen(status: AlarmStatus, onSnooze: () -> Unit, onStop: () -> Unit) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = LocalTime.now()
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                Modifier.padding(top = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    now.format(DateTimeFormatter.ofPattern("HH:mm")),
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Light,
                )
                Text("Alarm", style = MaterialTheme.typography.headlineMedium)
                Text(
                    when (status) {
                        AlarmStatus.PLAYING_TIDAL -> "Playing in TIDAL"
                        AlarmStatus.FALLBACK_SOUND -> "TIDAL didn't start, playing the alarm sound"
                        AlarmStatus.STARTING, AlarmStatus.OFF -> "Starting TIDAL…"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FilledTonalButton(onClick = onSnooze, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text("Snooze ${AlarmRingingActivity.SNOOZE_MINUTES} min", fontSize = 18.sp)
                }
                Button(onClick = onStop, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text("Stop", fontSize = 18.sp)
                }
            }
        }
    }
}
