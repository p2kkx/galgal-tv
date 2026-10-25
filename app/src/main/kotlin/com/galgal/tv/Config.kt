package com.galgal.tv

import android.content.Context
import java.io.File
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

/**
 * What to show: public Nextcloud share links (view-only is enough – no account credentials on the
 * TV). Deliberately a file, not TV settings – typing URLs with a remote is painful, and the list is
 * set up once. Same format as `bravia-screensaver`, so one file can serve both. Everything the viewer may change on
 * the couch (theme, slideshow, grid size) lives in [Prefs]; the slideshow keys here
 * (`intervalSeconds`, `shuffle`, `recursive`, `scaleMode`) only seed those settings.
 *
 * ```yaml
 * shares:
 *   - url: https://cloud.example.com/s/AbC123
 *     password: "secret"            # optional
 *     name: Familie                 # optional, label in the side bar
 *     folders: [Urlaub, Wandern]    # optional, each becomes its own side bar entry
 * collections: https://cloud.example.com/s/CoLl3  # optional: share of the album files, or  url: …  +  password: "…"
 * intervalSeconds: 30
 * ```
 *
 * Looked up in order (first existing wins):
 * 1. `/sdcard/Android/data/com.galgal.tv/files/galgal-tv.yaml` (`adb push` target, see README)
 * 2. `filesDir/galgal-tv.yaml`
 * 3. `galgal-tv.yaml` baked into the APK from `config/` (gitignored)
 */
data class AppConfig(
    val shares: List<Share>,
    /** Side bar entries in config order. */
    val roots: List<RootConfig>,
    val defaults: SettingDefaults,
    /**
     * Share link of the folder `galgal-collections/` (one `*.galgal.json` per album, written by the galgal apps), `null` = no albums.
     * Not a gallery: it is only read for the album files.
     */
    val collections: Share? = null,
    /** Why `collections:` was ignored (a typo there must not take the galleries down with it); shown in the settings. */
    val collectionsProblem: String? = null,
)

/**
 * One side bar entry. [name] is set when the config names it (`name:`) or points into a
 * subfolder; otherwise the share's own folder name from Nextcloud is used (see
 * `AppViewModel.rootLabel`), with [fallbackName] until that is known.
 */
data class RootConfig(val name: String?, val fallbackName: String, val sourceId: String, val path: String) {
    val key: String get() = "$sourceId|$path"
}

/** Initial values for the TV settings, used until the setting is changed on the TV. */
data class SettingDefaults(
    val slideshowSeconds: Int? = null,
    val shuffle: Boolean? = null,
    val recursive: Boolean? = null,
    val zoomPan: Boolean? = null,
)

sealed interface ConfigState {
    data class Loaded(val config: AppConfig, val origin: String) : ConfigState
    data class Missing(val expected: File) : ConfigState
    data class Invalid(val origin: String, val message: String) : ConfigState
}

const val CONFIG_FILE_NAME = "galgal-tv.yaml"

/** `https://host[/sub]/s/<token>`, also the `index.php/s/` variant. */
private val SHARE_LINK = Regex("""(https?://.+?)(?:/index\.php)?/s/([A-Za-z0-9]+)""")

object ConfigLoader {
    fun pushTarget(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, CONFIG_FILE_NAME)

    fun load(context: Context): ConfigState {
        val files = listOfNotNull(context.getExternalFilesDir(null), context.filesDir)
            .map { File(it, CONFIG_FILE_NAME) }
        val file = files.firstOrNull { it.isFile }
        val (text, origin) = when {
            file != null -> file.readText() to file.absolutePath
            else -> runCatching { context.assets.open(CONFIG_FILE_NAME).reader().use { it.readText() } }
                .getOrNull()?.let { it to "im APK eingebaut (config/$CONFIG_FILE_NAME)" }
                ?: return ConfigState.Missing(pushTarget(context))
        }
        return runCatching { ConfigState.Loaded(parse(text), origin) }
            .getOrElse { ConfigState.Invalid(origin, it.message ?: it.toString()) }
    }

    fun parse(text: String): AppConfig {
        val root = Load(LoadSettings.builder().build()).loadFromString(text) as? Map<*, *>
            ?: throw IllegalArgumentException("Datei ist leer oder kein YAML-Objekt")
        val roots = mutableListOf<RootConfig>()

        val shares = (root["shares"] as? List<*>).orEmpty().withIndex().map { (i, entry) ->
            val map = entry as? Map<*, *> ?: throw IllegalArgumentException("shares[${i + 1}] ist kein Objekt mit 'url'")
            val url = map.text("url")?.trimEnd('/') ?: throw IllegalArgumentException("shares[${i + 1}]: 'url' fehlt")
            val match = SHARE_LINK.matchEntire(url)
                ?: throw IllegalArgumentException("shares[${i + 1}]: '$url' ist kein Freigabelink (erwartet https://…/s/<token>)")
            val share = Share(match.groupValues[1], match.groupValues[2], map.text("password").orEmpty())
            val folders = (map["folders"] as? List<*>)?.map { it.toString().trim('/') }
                ?: listOf(map.text("folder")?.trim('/').orEmpty())
            val name = map.text("name")
            folders.forEach { folder ->
                val label = when {
                    name != null && folders.size > 1 -> "$name · ${folder.substringAfterLast('/')}"
                    name != null -> name
                    folder.isNotEmpty() -> folder.substringAfterLast('/')
                    else -> null
                }
                roots += RootConfig(label, "Freigabe ${i + 1}", share.id, folder)
            }
            share
        }

        require(roots.isNotEmpty()) { "'shares' fehlt oder ist leer" }
        var collectionsProblem: String? = null
        val collections = root["collections"]?.let {
            try {
                parseCollections(it)
            } catch (e: IllegalArgumentException) {
                collectionsProblem = e.message
                null
            }
        }

        val defaults = SettingDefaults(
            slideshowSeconds = root.text("intervalSeconds")?.toIntOrNull()?.coerceAtLeast(3),
            // Screensaver values: folder/true = shuffled, false = in order.
            shuffle = root.text("shuffle")?.lowercase()?.let { it != "false" },
            recursive = root.text("recursive")?.toBoolean(),
            zoomPan = root.text("scaleMode")?.lowercase()?.let { it == "zoomscrollfill" || it == "scrollfill" },
        )
        return AppConfig(shares, roots, defaults, collections, collectionsProblem)
    }

    /** `collections: <link>` or `collections: {url: <link>, password: "…"}`; empty means none. */
    private fun parseCollections(value: Any): Share? {
        val (url, password) = if (value is Map<*, *>) {
            (value.text("url") ?: throw IllegalArgumentException("collections: 'url' fehlt")) to value.text("password").orEmpty()
        } else {
            (value.toString().trim().takeIf { it.isNotEmpty() } ?: return null) to ""
        }
        val match = SHARE_LINK.matchEntire(url.trimEnd('/'))
            ?: throw IllegalArgumentException("collections: '$url' ist kein Freigabelink (erwartet https://…/s/<token>)")
        return Share(match.groupValues[1], match.groupValues[2], password)
    }

    private fun Map<*, *>.text(key: String) = this[key]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}
