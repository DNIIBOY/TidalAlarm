package com.danielnett.alarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.alarm.MusicType

/** Artwork, title and "Album · Artist · Shuffle" for [music]. */
@Composable
internal fun MusicSummary(music: Music, modifier: Modifier = Modifier, artworkSize: Dp = 48.dp, shuffle: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MusicArtwork(music.imageUrl, artworkSize)
        Column(Modifier.weight(1f)) {
            Text(music.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(music.type.displayName, music.subtitle.ifBlank { null }, "Shuffle".takeIf { shuffle })
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Rounded square artwork from [url], showing [icon] while it loads or when there is none. */
@Composable
internal fun MusicArtwork(url: String?, size: Dp, modifier: Modifier = Modifier, icon: ImageVector = Icons.Default.PlayArrow) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

private val MusicType.displayName: String
    get() =
        when (this) {
            MusicType.TRACK -> "Track"
            MusicType.ALBUM -> "Album"
            MusicType.PLAYLIST -> "Playlist"
        }
