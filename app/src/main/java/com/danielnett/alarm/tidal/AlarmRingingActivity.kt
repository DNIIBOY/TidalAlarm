package com.danielnett.alarm.tidal

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.danielnett.alarm.alarm.Alarm
import com.danielnett.alarm.alarm.AlarmStore
import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.tidal.AlarmVolumeService.AlarmStatus
import com.danielnett.alarm.ui.MusicArtwork
import com.danielnett.alarm.ui.theme.AlarmTheme
import coil3.compose.AsyncImage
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
    private val nowPlaying by lazy { TidalNowPlaying(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lifecycleScope.launch {
            AlarmVolumeService.status.first { it == AlarmStatus.OFF }
            finish()
        }
        val store = AlarmStore.get(this)
        val alarm = store.alarm(intent.getLongExtra(EXTRA_ALARM_ID, -1))
        val snoozeMinutes = alarm?.snoozeMinutes ?: Alarm.DEFAULT_SNOOZE_MINUTES
        nowPlaying.connect()
        setContent {
            val status by AlarmVolumeService.status.collectAsState()
            val playing by nowPlaying.current.collectAsState()
            AlarmTheme(darkTheme = true) {
                RingingScreen(
                    status = status,
                    label = alarm?.label?.ifBlank { null } ?: "Alarm",
                    music = alarm?.music,
                    nowPlaying = playing,
                    snoozeMinutes = snoozeMinutes,
                    onSnooze = {
                        alarm?.let { store.snooze(it.id, snoozeMinutes) }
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

    override fun onDestroy() {
        nowPlaying.disconnect()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarmId"

        /** Whether the page is in front; [AlarmVolumeService] brings it back while it is needed. */
        @Volatile var inFront = false
            private set
    }
}

@Composable
private fun RingingScreen(
    status: AlarmStatus,
    label: String,
    music: Music?,
    nowPlaying: NowPlaying?,
    snoozeMinutes: Int,
    onSnooze: () -> Unit,
    onStop: () -> Unit,
) {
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
                Modifier.padding(top = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    now.format(DateTimeFormatter.ofPattern("HH:mm")),
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Light,
                )
                Text(label, style = MaterialTheme.typography.headlineMedium)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // TIDAL's own track once it plays; until then (or without it) the alarm's music.
                val playing = nowPlaying?.takeIf { status == AlarmStatus.PLAYING_TIDAL }
                val coverModifier = Modifier.size(COVER_SIZE).clip(RoundedCornerShape(16.dp))
                when {
                    playing?.cover != null ->
                        Image(playing.cover.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = coverModifier)
                    playing?.coverUri != null ->
                        AsyncImage(playing.coverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = coverModifier)
                    music != null -> MusicArtwork(music.imageUrl, COVER_SIZE, Modifier.clip(RoundedCornerShape(16.dp)))
                }
                val title = playing?.title ?: music?.title
                val artist = if (playing != null) playing.artist else music?.subtitle
                if (title != null) {
                    Text(
                        title,
                        Modifier.padding(top = 24.dp),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!artist.isNullOrBlank()) {
                    Text(
                        artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    when (status) {
                        AlarmStatus.PLAYING_TIDAL -> "Playing in TIDAL"
                        AlarmStatus.FALLBACK_SOUND -> "TIDAL didn't start, playing the alarm sound"
                        AlarmStatus.STARTING, AlarmStatus.OFF -> "Starting TIDAL…"
                    },
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FilledTonalButton(onClick = onSnooze, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text("Snooze $snoozeMinutes min", fontSize = 18.sp)
                }
                Button(onClick = onStop, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text("Stop", fontSize = 18.sp)
                }
            }
        }
    }
}

private val COVER_SIZE = 240.dp
