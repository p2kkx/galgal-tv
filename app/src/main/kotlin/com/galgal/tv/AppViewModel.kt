package com.galgal.tv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch

private val screenIds = AtomicInteger()

/** Navigation entries. [lastFocused] is the grid key focus returns to when the screen is shown again. */
sealed class Screen(val id: String = "s${screenIds.incrementAndGet()}") {
    var lastFocused by mutableStateOf<String?>(null)
    /** Bumped to make the grid focus [lastFocused] again, e.g. after its tile was hidden. */
    var refocus by mutableIntStateOf(0)

    class Folder(val sourceId: String, val path: String, val title: String) : Screen() {
        val listingKey get() = "$sourceId|$path"
    }
    /** An album of the galgal apps; its pictures come from the configured shares, see [AppViewModel.loadAlbumMedia]. */
    class Album(val albumId: String, val title: String) : Screen()
    class Settings : Screen("settings")
    class Radio : Screen("radio")
    class Info : Screen("info")
    class Songs : Screen("songs")
    class Viewer(val items: List<Media>, val start: Int, val slideshow: Boolean, val origin: Screen) : Screen() {
        /** [Media.key] on screen, for the yellow key. */
        var currentKey by mutableStateOf<String?>(null)
    }
    class Player(val media: Media) : Screen()
}

/** Station list on the radio page; [stations] stays null until loaded. */
data class StationList(val stations: List<RadioStation>? = null, val error: String? = null, val loading: Boolean = false)

data class Listing(val entries: List<WebDavEntry>? = null, val error: String? = null, val loading: Boolean = false)

/** An album as listed in the side bar; [entries] are the pictures with a path that its file names. */
data class AlbumInfo(val id: String, val name: String, val entries: List<AlbumEntry>) {
    val rootKey get() = "album:$id"
}

/** The pictures of one album that were found on the shares; [media] stays null until loaded. */
data class AlbumListing(val media: List<Media>? = null, val error: String? = null, val loading: Boolean = false)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GalgalTvApplication
    val prefs get() = app.prefs
    val config get() = app.config
    val radio get() = app.radio
    val radioFavorites get() = app.radioFavorites
    val savedSongs get() = app.savedSongs

    /** Pushed screens above the root (rail + content). */
    val stack = mutableStateListOf<Screen>()

    private val rootScreens = mutableMapOf<String, Screen>()
    var selectedRoot by mutableStateOf<String?>(null)

    val listings = mutableStateMapOf<String, Listing>()

    /** Temporary per-session rotation in degrees, keyed by [Media.key]; never written to the file. */
    val rotations = mutableStateMapOf<String, Int>()

    /** Non-null while a slideshow over a whole folder tree is being collected. */
    var preparing by mutableStateOf<String?>(null)
        private set
    private var prepareJob: Job? = null

    val roots: List<RootConfig>
        get() = (config as? ConfigState.Loaded)?.config?.roots.orEmpty()

    fun share(sourceId: String): Share? = app.shares.firstOrNull { it.id == sourceId }

    /** Share id → folder name reported by Nextcloud, see [rootLabel]. */
    private val shareNames = mutableStateMapOf<String, String>()

    /** Config `name:` (or subfolder), else the share's Nextcloud folder name, else "Freigabe N". */
    fun rootLabel(root: RootConfig): String = root.name ?: shareNames[root.sourceId] ?: root.fallbackName

    private fun loadShareNames() {
        app.shares.filter { it.id !in shareNames }.forEach { share ->
            viewModelScope.launch { Nextcloud.displayName(share)?.let { shareNames[share.id] = it } }
        }
    }

    /** Albums of the galgal apps, `null` until loaded or without `collections:` in the config; [albumsError] only concerns them. */
    var albums by mutableStateOf<List<AlbumInfo>?>(null)
        private set
    var albumsError by mutableStateOf<String?>(null)
        private set
    var albumsLoading by mutableStateOf(false)
        private set
    val albumMedia = mutableStateMapOf<String, AlbumListing>()

    init {
        loadShareNames()
        loadAlbums()
    }

    /** Bumped by [reloadConfig]: whatever a load started before it finds out is dropped. */
    private var albumEpoch = 0

    /** The newest fetch of the album files wins (the button may be pressed while an older one is still running). */
    private var fetchSeq = 0
    private val mediaSeq = HashMap<String, Int>()

    /** At most this many album files are read at the same time (old graves pile up; a burst would get the whole TV throttled). */
    private val albumFileGate = Semaphore(4)

    /** Reads the album files of the `collections:` share. A failure keeps the albums shown so far and is reported in [albumsError]. */
    fun loadAlbums(force: Boolean = false) {
        if (!force && (albums != null || albumsLoading)) return
        viewModelScope.launch { fetchAlbums() }
    }

    private suspend fun fetchAlbums() {
        val share = (config as? ConfigState.Loaded)?.config?.collections
        if (share == null) {
            albums = null
            albumsError = null
            return
        }
        val epoch = albumEpoch
        val seq = ++fetchSeq
        fun current() = epoch == albumEpoch && seq == fetchSeq
        albumsLoading = true
        try {
            val files = Nextcloud.listFolder(share, "")
                .filter { !it.isDirectory && it.name.endsWith(".galgal.json") }
                .let { entries ->
                    coroutineScope {
                        entries.map { entry -> async { albumFileGate.withPermit { Nextcloud.readText(share, entry.path) }?.let(::parseAlbumFile) } }.awaitAll()
                    }
                }
                .filterNotNull()
            if (!current()) return
            albums = chooseAlbums(files).map { AlbumInfo(it.id, it.name.ifBlank { "Album" }, it.entries) }
            albumsError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (current()) albumsError = e.message ?: e.toString()
        } finally {
            if (current()) albumsLoading = false
        }
    }

    /** Header button of an album: read the album files again (new pictures, renamed album), then find its pictures again. */
    fun refreshAlbum(albumId: String) {
        viewModelScope.launch {
            fetchAlbums()
            loadAlbumMedia(albumId, force = true)
        }
    }

    /** Folder names of the shares as Nextcloud reports them, asked for the ones not known yet (a share that does not answer is missing). */
    private suspend fun shareFolderNames(): List<ShareName> = app.shares.mapNotNull { share ->
        val name = shareNames[share.id] ?: Nextcloud.displayName(share)?.also { shareNames[share.id] = it }
        name?.let { ShareName(share.id, it) }
    }

    /** A folder that is simply not there (wrong candidate path) is no failure; network and server errors are. */
    private fun isMissingFolder(e: Exception) = e.message?.startsWith("Nicht gefunden") == true

    /**
     * Finds the pictures of an album on the shares (every folder is listed once); what cannot be found is left out. If a share or
     * folder could not be reached the result is shown but marked incomplete in [AlbumListing.error] and the next visit asks again.
     */
    fun loadAlbumMedia(albumId: String, force: Boolean = false) {
        val album = albums?.firstOrNull { it.id == albumId } ?: return
        val current = albumMedia[albumId]
        if (!force && current != null && (current.loading || (current.media != null && current.error == null))) return
        albumMedia[albumId] = (current ?: AlbumListing()).copy(loading = true, error = null)
        val epoch = albumEpoch
        val seq = (mediaSeq[albumId] ?: 0) + 1
        mediaSeq[albumId] = seq
        viewModelScope.launch {
            val result = try {
                val names = shareFolderNames()
                var unreachable = app.shares.size - names.size
                val resolved = resolveAlbum(album.entries, names) { shareId, folder ->
                    share(shareId)?.let {
                        try {
                            Nextcloud.listFolder(it, folder)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (!isMissingFolder(e)) unreachable++
                            null
                        }
                    }
                }
                AlbumListing(
                    media = resolved.filter { Nextcloud.isMedia(it.entry) }.mapNotNull { r -> share(r.shareId)?.let { Nextcloud.toMedia(it, r.entry) } },
                    error = if (unreachable > 0) "Nicht alle Freigaben/Ordner waren erreichbar – Aktualisieren versucht es erneut." else null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AlbumListing(media = current?.media, error = e.message ?: e.toString())
            }
            if (epoch == albumEpoch && mediaSeq[albumId] == seq) albumMedia[albumId] = result
        }
    }

    /** The album's pictures without the hidden ones (the yellow key hides a picture everywhere), in the chosen sort order. */
    fun albumMediaOf(albumId: String): List<Media> {
        val hidden = prefs.hidden
        return sortMedia(albumMedia[albumId]?.media.orEmpty().filterNot { it.key in hidden })
    }

    fun rootScreen(key: String): Screen = rootScreens.getOrPut(key) {
        roots.firstOrNull { it.key == key }?.let { Screen.Folder(it.sourceId, it.path, rootLabel(it)) }
            ?: when (key) {
                "radio" -> Screen.Radio()
                "info" -> Screen.Info()
                else -> albums?.firstOrNull { it.rootKey == key }?.let { Screen.Album(it.id, it.name) } ?: Screen.Settings()
            }
    }

    fun currentRootKey(): String =
        selectedRoot?.takeIf { it in setOf("settings", "radio", "info") || roots.any { r -> r.key == it } || albums.orEmpty().any { a -> a.rootKey == it } }
            ?: roots.firstOrNull()?.key
            ?: "settings"

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop(): Screen? = stack.removeLastOrNull()

    fun reloadConfig() {
        app.reloadConfig()
        listings.clear()
        rootScreens.clear()
        shareNames.clear()
        loadShareNames()
        albumEpoch++ // loads that are still running belong to the old config
        albums = null
        albumsError = null
        albumsLoading = false
        albumMedia.clear()
        mediaSeq.clear()
        loadAlbums(force = true)
    }

    fun load(folder: Screen.Folder, force: Boolean = false) {
        val key = folder.listingKey
        val current = listings[key]
        if (!force && current != null && (current.entries != null || current.loading)) return
        val share = share(folder.sourceId) ?: return
        listings[key] = (current ?: Listing()).copy(loading = true, error = null)
        viewModelScope.launch {
            listings[key] = runCatching { Nextcloud.listFolder(share, folder.path) }
                .fold(
                    onSuccess = { Listing(entries = it) },
                    onFailure = { Listing(entries = current?.entries, error = it.message ?: it.toString()) },
                )
        }
    }

    fun sortMedia(media: List<Media>): List<Media> =
        if (prefs.newestFirst) media.sortedByDescending { it.dateMillis } else media.sortedBy { it.dateMillis }

    fun mediaOf(sourceId: String, entries: List<WebDavEntry>): List<Media> {
        val share = share(sourceId) ?: return emptyList()
        val hidden = prefs.hidden
        return sortMedia(entries.filter(Nextcloud::isMedia).map { Nextcloud.toMedia(share, it) }.filterNot { it.key in hidden })
    }

    fun openViewer(items: List<Media>, index: Int, origin: Screen) {
        if (items.isEmpty()) return
        push(Screen.Viewer(items, index.coerceIn(items.indices), slideshow = false, origin = origin))
    }

    /** Slideshow over [items] (images only), starting at [start] unless shuffled. */
    fun startSlideshow(items: List<Media>, start: Media?, origin: Screen, shuffle: Boolean = prefs.shuffle) {
        val images = items.filterNot { it.isVideo }
        if (images.isEmpty()) return
        val ordered = if (shuffle) images.shuffled() else images
        val index = if (shuffle || start == null) 0 else ordered.indexOfFirst { it.key == start.key }.coerceAtLeast(0)
        push(Screen.Viewer(ordered, index, slideshow = true, origin = origin))
    }

    /** Slideshow over a folder – with all subfolders if enabled in settings. */
    fun startFolderSlideshow(sourceId: String, path: String, origin: Screen) {
        val share = share(sourceId) ?: return
        if (!prefs.slideshowRecursive) {
            val cached = listings["$sourceId|$path"]?.entries
            if (cached != null) {
                startSlideshow(mediaOf(sourceId, cached), null, origin)
                return
            }
        }
        prepareJob?.cancel()
        preparing = "$sourceId|$path"
        prepareJob = viewModelScope.launch {
            try {
                val entries = if (prefs.slideshowRecursive) {
                    Nextcloud.listMediaRecursive(share, path)
                } else {
                    runCatching { Nextcloud.listFolder(share, path) }.getOrDefault(emptyList())
                }
                startSlideshow(mediaOf(sourceId, entries), null, origin)
            } finally {
                preparing = null
            }
        }
    }

    /** Slideshow over every configured album (with subfolders if enabled), mixed together. */
    fun startAllSlideshow(origin: Screen, shuffle: Boolean = prefs.shuffle) {
        if (roots.isEmpty()) return
        prepareJob?.cancel()
        preparing = "all"
        prepareJob = viewModelScope.launch {
            try {
                val media = roots.map { root ->
                    async {
                        val share = share(root.sourceId) ?: return@async emptyList()
                        val entries = runCatching {
                            if (prefs.slideshowRecursive) Nextcloud.listMediaRecursive(share, root.path)
                            else Nextcloud.listFolder(share, root.path)
                        }.getOrDefault(emptyList())
                        mediaOf(root.sourceId, entries)
                    }
                }.awaitAll().flatten()
                startSlideshow(if (shuffle) media else sortMedia(media), null, origin, shuffle)
            } finally {
                preparing = null
            }
        }
    }

    var radioPopular by mutableStateOf(StationList())
        private set
    var radioResults by mutableStateOf<StationList?>(null)
        private set
    var radioQuery by mutableStateOf("")

    fun loadRadioPopular(force: Boolean = false) {
        if (!force && (radioPopular.stations != null || radioPopular.loading)) return
        radioPopular = radioPopular.copy(loading = true, error = null)
        viewModelScope.launch {
            radioPopular = runCatching { RadioBrowser.popular() }.fold(
                onSuccess = { StationList(it) },
                onFailure = { StationList(radioPopular.stations, error = it.message ?: it.toString()) },
            )
        }
    }

    private var searchJob: Job? = null

    fun searchRadio(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            radioResults = null
            return
        }
        radioResults = StationList(loading = true)
        searchJob = viewModelScope.launch {
            radioResults = runCatching { RadioBrowser.search(query.trim()) }.fold(
                onSuccess = { StationList(it) },
                onFailure = { StationList(error = it.message ?: it.toString()) },
            )
        }
    }

    /** Radio key (anywhere in the app): stop, or start the last played station (else the first favourite). */
    fun toggleLastRadio() {
        if (radio.station != null) {
            radio.stop()
        } else {
            (radio.lastStation ?: radioFavorites.stations.firstOrNull())?.let(::toggleStation)
        }
    }

    /** Radio playing and nobody pressed a key for a while: random slideshow over everything, the radio keeps going. */
    fun startIdleSlideshow() {
        val top = stack.lastOrNull()
        if (radio.station == null || screenOff || preparing != null || top is Screen.Viewer || top is Screen.Player) return
        startAllSlideshow(top ?: rootScreen(currentRootKey()), shuffle = true)
    }

    /** Screen blacked out (radio keeps playing); any key turns it back on, see [MainActivity]. */
    var screenOff by mutableStateOf(false)

    /** OK on a station: play it, or stop if it is already playing. */
    fun toggleStation(station: RadioStation) {
        if (radio.station?.uuid == station.uuid) {
            radio.stop()
        } else {
            radio.play(station)
            viewModelScope.launch { RadioBrowser.countClick(station) }
        }
    }

    /**
     * Skip/wind keys while the radio plays in the viewer (also the idle slideshow): next/previous
     * favourite, wrapping around. A station that isn't a favourite continues with the first/last one.
     */
    fun switchFavorite(delta: Int) {
        val favorites = radioFavorites.stations
        if (radio.station == null || favorites.isEmpty()) return
        val from = favorites.indexOfFirst { it.uuid == radio.station?.uuid }
        val to = if (from < 0) (if (delta > 0) 0 else favorites.lastIndex) else Math.floorMod(from + delta, favorites.size)
        val station = favorites[to]
        radio.play(station)
        viewModelScope.launch { RadioBrowser.countClick(station) }
        notice = Notice("★ ${station.name}")
    }

    /** Short message at the bottom of the screen, see [App]; a new instance restarts its timer. */
    class Notice(val text: String)
    var notice by mutableStateOf<Notice?>(null)

    /** Blue key: note the song the radio is playing right now. */
    fun saveCurrentSong() {
        val station = radio.station
        val title = radio.nowPlaying
        notice = Notice(
            when {
                station == null -> "Es läuft kein Radio"
                title == null -> "${station.name} sendet keinen Titel"
                savedSongs.add(title, station.name) -> "Gespeichert: $title"
                else -> "Schon gespeichert: $title"
            },
        )
    }

    /** Long blue key: the saved songs, unless they are shown already. */
    fun showSavedSongs() {
        if (stack.lastOrNull() !is Screen.Songs) push(Screen.Songs())
    }

    /** True while focus is in the left rail of the root screen. */
    var railFocused by mutableStateOf(false)

    /** Yellow key: hide the image on screen (viewer) or the focused tile (grid) for good. */
    fun hideFocused() {
        val top = stack.lastOrNull()
        val screen = top ?: rootScreen(currentRootKey()).takeIf { !railFocused }
        val key = when (screen) {
            is Screen.Viewer -> screen.currentKey
            is Screen.Folder -> screen.lastFocused
            is Screen.Album -> screen.lastFocused
            else -> null
        }
        if (screen == null || key == null || key.startsWith("dir:") || key.startsWith("h:")) {
            notice = Notice("Gelb blendet das gewählte Bild aus")
            return
        }
        if (screen is Screen.Folder) {
            // Keep the focus in place: on the next tile, or the previous one at the end.
            val media = listings[screen.listingKey]?.entries?.let { mediaOf(screen.sourceId, it) }.orEmpty()
            val i = media.indexOfFirst { it.key == key }
            screen.lastFocused = (media.getOrNull(i + 1) ?: media.getOrNull(i - 1))?.key
            screen.refocus++
        }
        if (screen is Screen.Album) {
            val media = albumMediaOf(screen.albumId)
            val i = media.indexOfFirst { it.key == key }
            screen.lastFocused = (media.getOrNull(i + 1) ?: media.getOrNull(i - 1))?.key
            screen.refocus++
        }
        prefs.hide(key)
        notice = Notice("Ausgeblendet: ${key.substringAfterLast('/')} · Galerie im Menü, Gelb lang: zurückholen")
    }

    /** Long yellow on a gallery: show its hidden media again. */
    fun unhideGallery() {
        val root = roots.firstOrNull { it.key == currentRootKey() }
        if (stack.isNotEmpty() || root == null) {
            notice = Notice("Zum Zurückholen Galerie im Menü wählen und Gelb lang drücken")
            return
        }
        val dir = root.path.trim('/')
        val count = prefs.unhide { key ->
            val path = key.substringAfter('|')
            key.substringBefore('|') == root.sourceId && (dir.isEmpty() || path == dir || path.startsWith("$dir/"))
        }
        notice = Notice(if (count == 0) "Keine ausgeblendeten Bilder in ${rootLabel(root)}" else "$count ausgeblendete Bilder wieder eingeblendet")
    }

    fun cancelPreparing() {
        prepareJob?.cancel()
        preparing = null
    }
}
