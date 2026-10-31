package com.galgal.tv

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class RadioStation(
    val uuid: String,
    val name: String,
    val url: String,
    val favicon: String,
    val tags: String,
    val codec: String,
    val bitrate: Int,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("stationuuid", uuid)
        .put("name", name)
        .put("url_resolved", url)
        .put("favicon", favicon)
        .put("tags", tags)
        .put("codec", codec)
        .put("bitrate", bitrate)

    companion object {
        fun fromJson(o: JSONObject) = RadioStation(
            uuid = o.optString("stationuuid"),
            name = o.optString("name").trim(),
            url = o.optString("url_resolved").ifBlank { o.optString("url") },
            favicon = o.optString("favicon"),
            tags = o.optString("tags"),
            codec = o.optString("codec"),
            bitrate = o.optInt("bitrate"),
        )
    }
}

/** Community station directory https://www.radio-browser.info (no key; asks for a speaking User-Agent). */
object RadioBrowser {
    private const val BASE = "https://all.api.radio-browser.info/json"

    /** The directory is a handful of mirrors; the first one is the load-balanced alias, which sometimes answers 503. */
    private val MIRRORS = listOf(BASE, "https://de2.api.radio-browser.info/json")
    private val client = OkHttpClient()

    private suspend fun get(path: String): JSONArray = withContext(Dispatchers.IO) {
        var failure: Exception? = null
        for (base in MIRRORS + MIRRORS.first()) {
            val request = Request.Builder().url("$base/$path").header("User-Agent", "galgal-tv/1.0").build()
            try {
                return@withContext client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("radio-browser.info: HTTP ${response.code}")
                    JSONArray(response.body!!.string())
                }
            } catch (e: IOException) {
                failure = e
            }
        }
        throw failure!!
    }

    private suspend fun stations(query: String): List<RadioStation> {
        val array = get("stations/search?hidebroken=true&order=clickcount&reverse=true&$query")
        return (0 until array.length())
            .map { RadioStation.fromJson(array.getJSONObject(it)) }
            .filter { it.url.isNotBlank() }
            .distinctBy { it.name.lowercase() }
    }

    suspend fun popular(countryCode: String = "DE", limit: Int = 300) = stations("countrycode=$countryCode&limit=$limit")

    suspend fun search(name: String) = stations("name=${URLEncoder.encode(name, "UTF-8")}&limit=500")

    /** The directory ranks stations by plays; it asks clients to report them. */
    suspend fun countClick(station: RadioStation) {
        runCatching {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url("$BASE/url/${station.uuid}")
                    .header("User-Agent", "galgal-tv/1.0")
                    .post(ByteArray(0).toRequestBody())
                    .build()
                client.newCall(request).execute().close()
            }
        }
    }
}

/**
 * Background radio while browsing photos. Lives in the application, so it keeps playing across
 * screens; it stops when the app goes to the background (see [MainActivity.onStop]) and pauses
 * while a video plays.
 */
@OptIn(UnstableApi::class)
class RadioPlayer(private val context: Context) {
    var station by mutableStateOf<RadioStation?>(null)
        private set
    /** Current track from the stream's ICY metadata, if the station sends it. */
    var nowPlaying by mutableStateOf<String?>(null)
        private set
    var buffering by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var pausedForVideo = false
    private val sp = context.getSharedPreferences("galgal_tv_radio", Context.MODE_PRIVATE)

    /** Last played station, kept across app starts for the radio key. */
    val lastStation: RadioStation?
        get() = sp.getString("last", null)?.let { runCatching { RadioStation.fromJson(JSONObject(it)) }.getOrNull() }

    private val player: ExoPlayer by lazy {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("galgal-tv/1.0")
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        buffering = state == Player.STATE_BUFFERING
                    }

                    override fun onMediaMetadataChanged(metadata: MediaMetadata) {
                        nowPlaying = listOfNotNull(metadata.artist, metadata.title)
                            .joinToString(" – ")
                            .takeIf { it.isNotBlank() }
                    }

                    override fun onPlayerError(e: PlaybackException) {
                        error = "Sender nicht erreichbar (${e.errorCodeName})"
                        buffering = false
                    }
                })
            }
    }

    fun play(station: RadioStation) {
        this.station = station
        sp.edit().putString("last", station.toJson().toString()).apply()
        nowPlaying = null
        error = null
        pausedForVideo = false
        player.setMediaItem(MediaItem.fromUri(station.url))
        player.prepare()
        player.playWhenReady = true
    }

    fun stop() {
        if (station == null) return
        player.stop()
        station = null
        nowPlaying = null
        buffering = false
        pausedForVideo = false
    }

    fun pauseForVideo() {
        if (station != null && player.playWhenReady) {
            player.playWhenReady = false
            pausedForVideo = true
        }
    }

    fun resumeAfterVideo() {
        if (pausedForVideo && station != null) {
            // Live stream: start fresh instead of continuing from the stale buffer.
            player.seekToDefaultPosition()
            player.prepare()
            player.playWhenReady = true
        }
        pausedForVideo = false
    }
}

/** Favourite stations, stored on the TV. */
class RadioFavorites(context: Context) {
    private val sp = context.getSharedPreferences("galgal_tv_radio", Context.MODE_PRIVATE)

    val stations = mutableStateListOf<RadioStation>().apply {
        val array = runCatching { JSONArray(sp.getString("favorites", "[]")) }.getOrDefault(JSONArray())
        addAll((0 until array.length()).map { RadioStation.fromJson(array.getJSONObject(it)) })
    }

    operator fun contains(station: RadioStation) = stations.any { it.uuid == station.uuid }

    fun toggle(station: RadioStation) {
        if (!stations.removeAll { it.uuid == station.uuid }) stations.add(station)
        save()
    }

    /** Moves a favourite by [delta] places (clamped to the list). */
    fun move(station: RadioStation, delta: Int) {
        val from = stations.indexOfFirst { it.uuid == station.uuid }
        if (from < 0) return
        val to = (from + delta).coerceIn(stations.indices)
        if (to == from) return
        stations.add(to, stations.removeAt(from))
        save()
    }

    private fun save() {
        sp.edit().putString("favorites", JSONArray(stations.map { it.toJson() }).toString()).apply()
    }
}

data class SavedSong(val title: String, val station: String, val savedMillis: Long) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("station", station).put("saved", savedMillis)

    companion object {
        fun fromJson(o: JSONObject) = SavedSong(o.optString("title"), o.optString("station"), o.optLong("saved"))
    }
}

/** Songs noted with the blue key while the radio played, newest first, stored on the TV. */
class SavedSongs(context: Context) {
    private val sp = context.getSharedPreferences("galgal_tv_radio", Context.MODE_PRIVATE)

    val songs = mutableStateListOf<SavedSong>().apply {
        val array = runCatching { JSONArray(sp.getString("songs", "[]")) }.getOrDefault(JSONArray())
        addAll((0 until array.length()).map { SavedSong.fromJson(array.getJSONObject(it)) })
    }

    /** False if [title] is already the newest entry (key pressed twice for the same song). */
    fun add(title: String, station: String): Boolean {
        if (songs.firstOrNull()?.title == title) return false
        songs.add(0, SavedSong(title, station, System.currentTimeMillis()))
        save()
        return true
    }

    fun remove(song: SavedSong) {
        songs.remove(song)
        save()
    }

    private fun save() {
        sp.edit().putString("songs", JSONArray(songs.map { it.toJson() }).toString()).apply()
    }
}
