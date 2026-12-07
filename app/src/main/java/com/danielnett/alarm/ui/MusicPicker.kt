package com.danielnett.alarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.alarm.MusicType
import com.danielnett.alarm.tidal.SearchResults
import com.danielnett.alarm.tidal.TidalCatalog
import com.danielnett.alarm.tidal.TidalCatalogException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PickerTab(val label: String) { SEARCH("Search"), PLAYLISTS("Playlists"), FAVOURITES("Favourites"), LINK("Link") }

private sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Loaded<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** One tab's results; kept for as long as the picker is open so switching tabs doesn't reload. */
private class Loader<T>(private val scope: CoroutineScope, private val load: suspend () -> T) {
    var state by mutableStateOf<Load<T>>(Load.Idle)
        private set
    private var job: Job? = null

    fun loadOnce() {
        if (state == Load.Idle) reload()
    }

    fun reload(afterMillis: Long = 0) {
        job?.cancel()
        job = scope.launch {
            delay(afterMillis)
            state = Load.Loading
            state = try {
                Load.Loaded(load())
            } catch (e: TidalCatalogException) {
                Load.Failed(e.message ?: "Something went wrong")
            }
        }
    }

    fun clear() {
        job?.cancel()
        state = Load.Idle
    }
}

private data class Favourites(val tracks: List<Music>, val albums: List<Music>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPicker(catalog: TidalCatalog, loggedIn: Boolean, onLogin: () -> Unit, onPicked: (Music) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(PickerTab.SEARCH) }
    var query by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    val search = remember { Loader(scope) { catalog.search(query.trim()) } }
    val playlists = remember { Loader(scope) { catalog.myPlaylists() } }
    val favourites = remember { Loader(scope) { Favourites(catalog.favouriteTracks(), catalog.favouriteAlbums()) } }
    val resolved = remember { Loader(scope) { catalog.resolveLink(link) } }

    // Collections belong to whoever is logged in, so start over when that changes.
    LaunchedEffect(loggedIn) {
        playlists.clear()
        favourites.clear()
    }
    LaunchedEffect(tab, loggedIn) {
        if (loggedIn) when (tab) {
            PickerTab.PLAYLISTS -> playlists.loadOnce()
            PickerTab.FAVOURITES -> favourites.loadOnce()
            else -> Unit
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Choose music") },
                navigationIcon = {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                PickerTab.entries.forEach {
                    Tab(selected = tab == it, onClick = { tab = it }, text = { Text(it.label) })
                }
            }
            when (tab) {
                PickerTab.SEARCH -> SearchTab(
                    query = query,
                    onQueryChange = {
                        query = it
                        if (it.isBlank()) search.clear() else search.reload(afterMillis = SEARCH_DEBOUNCE_MILLIS)
                    },
                    onSearch = { if (query.isNotBlank()) search.reload() },
                    state = search.state,
                    onPicked = onPicked,
                )
                PickerTab.PLAYLISTS ->
                    if (!loggedIn) LoginPrompt("Log in to choose from your own and saved playlists.", onLogin)
                    else LoadedList(playlists.state, onRetry = { playlists.reload() }) { items ->
                        if (items.isEmpty()) message("You have no playlists yet.")
                        else musicItems(items, onPicked)
                    }
                PickerTab.FAVOURITES ->
                    if (!loggedIn) LoginPrompt("Log in to choose from your favourite tracks and albums.", onLogin)
                    else LoadedList(favourites.state, onRetry = { favourites.reload() }) { (tracks, albums) ->
                        if (tracks.isEmpty() && albums.isEmpty()) message("You have no favourite tracks or albums yet.")
                        section("Tracks", tracks, onPicked)
                        section("Albums", albums, onPicked)
                    }
                PickerTab.LINK -> LinkTab(
                    link = link,
                    onLinkChange = {
                        link = it
                        resolved.clear()
                    },
                    onResolve = { if (link.isNotBlank()) resolved.reload() },
                    state = resolved.state,
                    onPicked = onPicked,
                )
            }
        }
    }
}

private const val SEARCH_DEBOUNCE_MILLIS = 400L

@Composable
private fun SearchTab(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    state: Load<SearchResults>,
    onPicked: (Music) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            placeholder = { Text("Tracks, albums, playlists") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear") }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                onSearch()
                keyboard?.hide()
            }),
        )
        if (state == Load.Idle) {
            Message("Search TIDAL for something to wake up to.")
        } else {
            LoadedList(state, onRetry = onSearch) { (tracks, albums, playlists) ->
                if (tracks.isEmpty() && albums.isEmpty() && playlists.isEmpty()) message("Nothing found.")
                section("Tracks", tracks, onPicked)
                section("Albums", albums, onPicked)
                section("Playlists", playlists, onPicked)
            }
        }
    }
}

@Composable
private fun LinkTab(
    link: String,
    onLinkChange: (String) -> Unit,
    onResolve: () -> Unit,
    state: Load<Music?>,
    onPicked: (Music) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "In the TIDAL app, choose Share › Copy link on a track, album or playlist, then paste it here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = link,
            onValueChange = onLinkChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://tidal.com/browse/track/…") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onResolve() }),
            maxLines = 4,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch {
                    val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                    if (!text.isNullOrBlank()) {
                        onLinkChange(text)
                        onResolve()
                    }
                }
            }) { Text("Paste") }
            Button(onClick = onResolve, enabled = link.isNotBlank()) { Text("Find") }
        }
        when (state) {
            Load.Idle -> Unit
            Load.Loading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            is Load.Failed -> ErrorText(state.message, onResolve)
            is Load.Loaded -> {
                val music = state.value
                if (music == null) {
                    Text("That doesn't look like a TIDAL track, album or playlist link.", color = MaterialTheme.colorScheme.error)
                } else {
                    MusicRow(music, onClick = { onPicked(music) })
                    Button(onClick = { onPicked(music) }, modifier = Modifier.fillMaxWidth()) { Text("Use this") }
                }
            }
        }
    }
}

/** Shows [state] as a progress indicator, an error with retry, or the list [content] builds. */
@Composable
private fun <T> LoadedList(state: Load<T>, onRetry: () -> Unit, content: LazyListScope.(T) -> Unit) {
    when (state) {
        Load.Idle, Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is Load.Failed -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { ErrorText(state.message, onRetry) }
        is Load.Loaded -> LazyColumn(Modifier.fillMaxSize()) { content(state.value) }
    }
}

private fun LazyListScope.section(title: String, items: List<Music>, onPicked: (Music) -> Unit) {
    if (items.isEmpty()) return
    item(key = "header-$title") {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    musicItems(items, onPicked, keyPrefix = title)
}

private fun LazyListScope.musicItems(items: List<Music>, onPicked: (Music) -> Unit, keyPrefix: String = "") {
    items(items, key = { "$keyPrefix-${it.type}-${it.id}" }) { MusicRow(it, onClick = { onPicked(it) }) }
}

private fun LazyListScope.message(text: String) {
    item { Message(text) }
}

@Composable
private fun MusicRow(music: Music, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            AsyncImage(
                model = music.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        },
        headlineContent = { Text(music.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(music.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Text(
                when (music.type) {
                    MusicType.TRACK -> "Track"
                    MusicType.ALBUM -> "Album"
                    MusicType.PLAYLIST -> "Playlist"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

@Composable
private fun LoginPrompt(text: String, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onLogin) { Text("Log in to TIDAL") }
    }
}

@Composable
private fun ErrorText(message: String, onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
