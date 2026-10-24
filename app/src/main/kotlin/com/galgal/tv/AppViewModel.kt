package com.galgal.tv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val screenIds = AtomicInteger()

/** Navigation entries. [lastFocused] is the grid key focus returns to when the screen is shown again. */
sealed class Screen(val id: String = "s${screenIds.incrementAndGet()}") {
    var lastFocused by mutableStateOf<String?>(null)

    class Folder(val sourceId: String, val path: String, val title: String) : Screen() {
        val listingKey get() = "$sourceId|$path"
    }
    class Settings : Screen("settings")
    class Viewer(val items: List<Media>, val start: Int, val slideshow: Boolean, val origin: Screen) : Screen()
    class Player(val media: Media) : Screen()
}

data class Listing(val entries: List<WebDavEntry>? = null, val error: String? = null, val loading: Boolean = false)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GalgalTvApplication
    val prefs get() = app.prefs
    val config get() = app.config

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

    init {
        loadShareNames()
    }

    fun rootScreen(key: String): Screen = rootScreens.getOrPut(key) {
        roots.firstOrNull { it.key == key }?.let { Screen.Folder(it.sourceId, it.path, rootLabel(it)) } ?: Screen.Settings()
    }

    fun currentRootKey(): String =
        selectedRoot?.takeIf { it == "settings" || roots.any { r -> r.key == it } }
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
        return sortMedia(entries.filter(Nextcloud::isMedia).map { Nextcloud.toMedia(share, it) })
    }

    fun openViewer(items: List<Media>, index: Int, origin: Screen) {
        if (items.isEmpty()) return
        push(Screen.Viewer(items, index.coerceIn(items.indices), slideshow = false, origin = origin))
    }

    /** Slideshow over [items] (images only), starting at [start] unless shuffled. */
    fun startSlideshow(items: List<Media>, start: Media?, origin: Screen) {
        val images = items.filterNot { it.isVideo }
        if (images.isEmpty()) return
        val ordered = if (prefs.shuffle) images.shuffled() else images
        val index = if (prefs.shuffle || start == null) 0 else ordered.indexOfFirst { it.key == start.key }.coerceAtLeast(0)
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

    fun cancelPreparing() {
        prepareJob?.cancel()
        preparing = null
    }
}
