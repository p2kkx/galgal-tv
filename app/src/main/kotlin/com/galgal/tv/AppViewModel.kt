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

    class Folder(val path: String, val title: String) : Screen()
    class Settings : Screen("settings")
    class Viewer(val items: List<Media>, val start: Int, val slideshow: Boolean, val origin: Screen) : Screen()
    class Player(val media: Media) : Screen()
    class Login : Screen()
}

data class Listing(val entries: List<WebDavEntry>? = null, val error: String? = null, val loading: Boolean = false)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GalgalTvApplication
    val prefs get() = app.prefs
    val config get() = app.config
    val server get() = app.server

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

    /** Config is fine, but nobody has signed in on this TV yet. */
    val needsLogin: Boolean
        get() = config is ConfigState.Loaded && server == null

    val configServer: ConfigServer?
        get() = (config as? ConfigState.Loaded)?.config?.server

    fun onLoggedIn(credentials: Credentials) {
        val root = configServer?.serverRoot ?: return
        app.credentials.save(root, credentials)
        listings.clear()
    }

    fun logout() {
        val current = server
        app.credentials.clear()
        listings.clear()
        if (current != null) viewModelScope.launch { Nextcloud.revokeAppPassword(current) }
    }

    val folders: List<FolderConfig>
        get() = (config as? ConfigState.Loaded)?.config?.folders.orEmpty()

    fun rootScreen(key: String): Screen = rootScreens.getOrPut(key) {
        if (key == "settings") Screen.Settings() else Screen.Folder(key.removePrefix("folder:"), "")
    }

    fun currentRootKey(): String =
        selectedRoot?.takeIf { it == "settings" || folders.any { f -> "folder:${f.path}" == it } }
            ?: folders.firstOrNull()?.let { "folder:${it.path}" }
            ?: "settings"

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop(): Screen? = stack.removeLastOrNull()

    fun reloadConfig() {
        app.reloadConfig()
        listings.clear()
        rootScreens.clear()
    }

    fun load(path: String, force: Boolean = false) {
        val current = listings[path]
        if (!force && current != null && (current.entries != null || current.loading)) return
        val server = server ?: return
        listings[path] = (current ?: Listing()).copy(loading = true, error = null)
        viewModelScope.launch {
            listings[path] = runCatching { Nextcloud.listFolder(server, path) }
                .fold(
                    onSuccess = { Listing(entries = it) },
                    onFailure = { Listing(entries = current?.entries, error = it.message ?: it.toString()) },
                )
        }
    }

    fun sortMedia(media: List<Media>): List<Media> =
        if (prefs.newestFirst) media.sortedByDescending { it.dateMillis } else media.sortedBy { it.dateMillis }

    fun mediaOf(entries: List<WebDavEntry>): List<Media> {
        val server = server ?: return emptyList()
        return sortMedia(entries.filter(Nextcloud::isMedia).map { Nextcloud.toMedia(server, it) })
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
    fun startFolderSlideshow(path: String, origin: Screen) {
        val server = server ?: return
        if (!prefs.slideshowRecursive) {
            val cached = listings[path]?.entries
            if (cached != null) {
                startSlideshow(mediaOf(cached), null, origin)
                return
            }
        }
        prepareJob?.cancel()
        preparing = path
        prepareJob = viewModelScope.launch {
            try {
                val entries = if (prefs.slideshowRecursive) {
                    Nextcloud.listMediaRecursive(server, path)
                } else {
                    runCatching { Nextcloud.listFolder(server, path) }.getOrDefault(emptyList())
                }
                startSlideshow(mediaOf(entries), null, origin)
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
