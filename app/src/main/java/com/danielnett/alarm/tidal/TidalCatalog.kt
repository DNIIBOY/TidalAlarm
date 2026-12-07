package com.danielnett.alarm.tidal

import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.alarm.MusicType
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A catalog request failed; [message] is fit to show the user. */
class TidalCatalogException(message: String) : Exception(message)

data class SearchResults(val tracks: List<Music>, val albums: List<Music>, val playlists: List<Music>)

/**
 * Reads the TIDAL catalog and the user's collection through the TIDAL Open API v2 (JSON:API).
 * Every listing is a single request thanks to nested includes, plus follow-up pages for collections.
 */
class TidalCatalog(private val account: TidalAccount) {
    @Volatile private var userCountry: String? = null

    suspend fun search(query: String): SearchResults {
        val doc = get(
            url("searchResults")
                .addQueryParameter("filter[query]", query)
                .addQueryParameter("countryCode", countryCode())
                .addEncodedQueryParameter("include", "$TRACK_INCLUDES_NESTED,albums.artists,albums.coverArt,playlists.coverArt")
                .build(),
        )
        val result = doc.data.optJSONObject(0)?.optJSONObject("relationships")
            ?: return SearchResults(emptyList(), emptyList(), emptyList())
        fun section(name: String) = identifiers(result.optJSONObject(name)?.optJSONArray("data")).mapNotNull { doc.music(it) }
        return SearchResults(section("tracks"), section("albums"), section("playlists"))
    }

    /** Playlists the user created, followed by the ones they added to their collection. */
    suspend fun myPlaylists(): List<Music> {
        requireLogin()
        val own = pages(
            url("playlists")
                .addQueryParameter("filter[owners.id]", "me")
                .addQueryParameter("countryCode", countryCode())
                .addEncodedQueryParameter("include", "coverArt")
                .build(),
        )
        val collected = pages(
            url("userCollectionPlaylists/me/relationships/items")
                .addQueryParameter("collectionView", "FLAT")
                .addEncodedQueryParameter("include", "items.coverArt")
                .build(),
        )
        return (own + collected).distinctBy { it.id }
    }

    suspend fun favouriteTracks(): List<Music> {
        requireLogin()
        return pages(
            url("userCollectionTracks/me/relationships/items")
                .addEncodedQueryParameter("include", "items.artists,items.albums.coverArt")
                .build(),
        )
    }

    suspend fun favouriteAlbums(): List<Music> {
        requireLogin()
        return pages(
            url("userCollectionAlbums/me/relationships/items")
                .addEncodedQueryParameter("include", "items.artists,items.coverArt")
                .build(),
        )
    }

    /** The track, album or playlist a pasted TIDAL link points at, or null if [text] holds no such link. */
    suspend fun resolveLink(text: String): Music? {
        val match = LINK.find(text) ?: return null
        val (kind, id) = match.destructured
        val (path, include) = when (kind.lowercase()) {
            "track" -> "tracks" to TRACK_INCLUDES
            "album" -> "albums" to "artists,coverArt"
            else -> "playlists" to "coverArt"
        }
        val doc = get(
            url(path)
                .addQueryParameter("filter[id]", id)
                .addQueryParameter("countryCode", countryCode())
                .addEncodedQueryParameter("include", include)
                .build(),
        )
        return doc.data.optJSONObject(0)?.let { doc.music(it) }
            ?: throw TidalCatalogException("That $kind isn't available on TIDAL")
    }

    /**
     * What to open for [music]. TIDAL's links can't shuffle, so with [shuffle] an album or playlist
     * becomes one random track from it. Falls back to [music] itself when the lookup fails or takes
     * too long: an alarm must play something.
     */
    suspend fun playable(music: Music, shuffle: Boolean): Music {
        if (!shuffle || music.type == MusicType.TRACK) return music
        val id =
            try {
                withTimeoutOrNull(SHUFFLE_TIMEOUT_MS) { trackIds(music).randomOrNull() }
            } catch (e: TidalCatalogException) {
                null
            }
        return if (id == null) music else Music(MusicType.TRACK, id, music.title, music.subtitle, music.imageUrl)
    }

    /** IDs of the tracks in an album or playlist, up to [MAX_SHUFFLE_TRACKS]. */
    private suspend fun trackIds(music: Music): List<String> {
        val path = if (music.type == MusicType.ALBUM) "albums" else "playlists"
        val ids = mutableListOf<String>()
        var next: HttpUrl? =
            url("$path/${music.id}/relationships/items").addQueryParameter("countryCode", countryCode()).build()
        while (next != null && ids.size < MAX_SHUFFLE_TRACKS) {
            val doc = get(next)
            for (i in 0 until doc.data.length()) {
                val item = doc.data.getJSONObject(i)
                if (item.optString("type") == "tracks") ids += item.getString("id")
            }
            next = doc.links?.optString("next")?.takeIf { it.isNotEmpty() }?.let { "$BASE$it".toHttpUrl() }
        }
        return ids
    }

    private fun requireLogin() {
        if (!account.loggedIn.value) throw TidalCatalogException("Log in to TIDAL to see your collection")
    }

    private suspend fun countryCode(): String {
        if (account.loggedIn.value) {
            userCountry?.let { return it }
            val country = runCatching {
                get(url("users/me").build()).data.optJSONObject(0)?.optJSONObject("attributes")?.optString("country")
            }.getOrNull()
            if (!country.isNullOrBlank()) return country.also { userCountry = it }
        } else {
            userCountry = null
        }
        return Locale.getDefault().country.ifBlank { "US" }
    }

    /** Follows `links.next` until [MAX_ITEMS] items are loaded. */
    private suspend fun pages(first: HttpUrl): List<Music> {
        val items = mutableListOf<Music>()
        var next: HttpUrl? = first
        while (next != null && items.size < MAX_ITEMS) {
            val doc = get(next)
            for (i in 0 until doc.data.length()) doc.music(doc.data.getJSONObject(i))?.let(items::add)
            next = doc.links?.optString("next")?.takeIf { it.isNotEmpty() }?.let { "$BASE$it".toHttpUrl() }
        }
        return items.take(MAX_ITEMS)
    }

    private suspend fun get(url: HttpUrl): Document {
        val token = account.token() ?: throw TidalCatalogException("Can't reach TIDAL. Check your connection.")
        val request = Request.Builder()
            .url(url)
            .header("accept", "application/vnd.api+json")
            .header("Authorization", "Bearer $token")
            .build()
        val body = try {
            http.newCall(request).await().use { response ->
                if (!response.isSuccessful) throw TidalCatalogException(errorMessage(response.code))
                response.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            throw TidalCatalogException("Can't reach TIDAL. Check your connection.")
        }
        return try {
            Document(JSONObject(body))
        } catch (e: JSONException) {
            throw TidalCatalogException("TIDAL sent an unexpected response")
        }
    }

    private fun errorMessage(code: Int): String = when (code) {
        401, 403 -> if (account.loggedIn.value) "TIDAL refused the request. Try logging in again." else "Log in to TIDAL to see this"
        404 -> "Not found on TIDAL"
        429 -> "Too many requests to TIDAL. Try again in a moment."
        in 500..599 -> "TIDAL is having trouble. Try again later."
        else -> "TIDAL request failed (HTTP $code)"
    }

    private companion object {
        const val BASE = "https://openapi.tidal.com/v2"
        const val MAX_ITEMS = 100
        // 10 pages of 20: enough variety without holding the alarm up.
        const val MAX_SHUFFLE_TRACKS = 200
        const val SHUFFLE_TIMEOUT_MS = 8_000L
        const val TRACK_INCLUDES = "artists,albums.coverArt"
        const val TRACK_INCLUDES_NESTED = "tracks.artists,tracks.albums.coverArt"

        /** `tidal.com/track/1`, `tidal.com/browse/album/2`, `listen.tidal.com/playlist/<uuid>`, … */
        val LINK = Regex("""tidal\.com/(?:browse/)?(track|album|playlist)/([0-9A-Za-z-]+)""", RegexOption.IGNORE_CASE)

        val http = OkHttpClient()

        fun url(path: String): HttpUrl.Builder = "$BASE/$path".toHttpUrl().newBuilder()
    }
}

/** A JSON:API document with its resources indexed by type and id. */
private class Document(json: JSONObject) {
    /** Always an array: single-resource documents are wrapped. */
    val data: JSONArray = json.optJSONArray("data") ?: JSONArray().apply { json.optJSONObject("data")?.let(::put) }
    val links: JSONObject? = json.optJSONObject("links")
    private val resources = HashMap<String, JSONObject>()

    init {
        fun index(array: JSONArray?) {
            if (array == null) return
            for (i in 0 until array.length()) {
                val r = array.getJSONObject(i)
                if (r.has("attributes")) resources[key(r)] = r
            }
        }
        index(data)
        index(json.optJSONArray("included"))
    }

    /** Maps a resource or a resource identifier to [Music]; null for other types or missing resources. */
    fun music(ref: JSONObject): Music? {
        val r = resources[key(ref)] ?: return null
        val a = r.getJSONObject("attributes")
        val id = r.getString("id")
        return when (r.getString("type")) {
            "tracks" -> Music(
                MusicType.TRACK, id, titled(a), artists(r),
                related(r, "albums").firstOrNull()?.let { cover(it) },
            )
            "albums" -> Music(MusicType.ALBUM, id, titled(a), artists(r), cover(r))
            "playlists" -> {
                val count = a.optInt("numberOfItems", -1)
                Music(
                    MusicType.PLAYLIST, id, a.optString("name"),
                    if (count < 0) "Playlist" else if (count == 1) "1 track" else "$count tracks",
                    cover(r),
                )
            }
            else -> null
        }
    }

    private fun titled(a: JSONObject): String {
        val title = a.optString("title")
        val version = a.optString("version").takeUnless { a.isNull("version") || it.isBlank() }
        return if (version == null || title.contains(version, ignoreCase = true)) title else "$title ($version)"
    }

    private fun artists(r: JSONObject): String =
        related(r, "artists").map { it.getJSONObject("attributes").optString("name") }.filter { it.isNotBlank() }.joinToString(", ")

    /** The cover art file closest to, but not smaller than, the list's image size. */
    private fun cover(r: JSONObject): String? {
        val files = related(r, "coverArt").firstOrNull()?.getJSONObject("attributes")?.optJSONArray("files") ?: return null
        val sized = (0 until files.length()).map { files.getJSONObject(it) }
            .map { it.optString("href") to (it.optJSONObject("meta")?.optInt("width") ?: 0) }
            .filter { it.first.isNotEmpty() }
        return (sized.filter { it.second >= IMAGE_WIDTH }.minByOrNull { it.second } ?: sized.maxByOrNull { it.second })?.first
    }

    private fun related(r: JSONObject, name: String): List<JSONObject> =
        identifiers(r.optJSONObject("relationships")?.optJSONObject(name)?.optJSONArray("data")).mapNotNull { resources[key(it)] }

    private fun key(r: JSONObject) = r.optString("type") + "/" + r.optString("id")
}

/** Smallest artwork width worth loading for a list row. */
private const val IMAGE_WIDTH = 320

private fun identifiers(array: JSONArray?): List<JSONObject> =
    if (array == null) emptyList() else (0 until array.length()).map { array.getJSONObject(it) }

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, r, _ -> r.close() }
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
    })
}
