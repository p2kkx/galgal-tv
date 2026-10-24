package com.galgal.tv

import android.content.Context
import java.io.File
import org.json.JSONObject

/**
 * Server access + which folders to show. Deliberately a file, not TV settings: typing a server
 * URL and password with a remote is painful, and the folder list is set up once. Everything the
 * viewer may want to change on the couch (theme, slideshow, grid size) lives in [Prefs] instead.
 *
 * Looked up in order (first existing wins):
 * 1. `/sdcard/Android/data/com.galgal.tv/files/galgal-tv.json` (`adb push` target, see README)
 * 2. `filesDir/galgal-tv.json` (internal, e.g. via `adb shell run-as`)
 */
data class AppConfig(val server: ServerConfig, val folders: List<FolderConfig>)

data class FolderConfig(val name: String, val path: String)

data class ServerConfig(
    /** Server root, e.g. `https://cloud.example.com` – auth is added to every request below it. */
    val serverRoot: String,
    /** WebDAV root of the user's files, folder paths are relative to it. */
    val davBase: String,
    val user: String,
    val password: String,
    /** Use Nextcloud's server-side preview endpoint for thumbnails (plain WebDAV servers: false). */
    val previews: Boolean,
)

sealed interface ConfigState {
    data class Loaded(val config: AppConfig, val file: File) : ConfigState
    data class Missing(val expected: File) : ConfigState
    data class Invalid(val file: File, val message: String) : ConfigState
}

const val CONFIG_FILE_NAME = "galgal-tv.json"

object ConfigLoader {
    fun candidates(context: Context): List<File> =
        listOfNotNull(context.getExternalFilesDir(null), context.filesDir).map { File(it, CONFIG_FILE_NAME) }

    fun load(context: Context): ConfigState {
        val candidates = candidates(context)
        val file = candidates.firstOrNull { it.exists() } ?: return ConfigState.Missing(candidates.first())
        return runCatching { ConfigState.Loaded(parse(file.readText()), file) }
            .getOrElse { ConfigState.Invalid(file, it.message ?: it.toString()) }
    }

    fun parse(text: String): AppConfig {
        val root = JSONObject(text)
        val server = root.getJSONObject("server")
        val url = server.getString("url").trim().trimEnd('/')
            .let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        val user = server.getString("user")
        // Nextcloud base URL → standard user files endpoint; a full WebDAV URL is taken as is.
        val isDavUrl = "/remote.php/" in url || server.optBoolean("plainWebdav", false)
        val serverRoot = url.substringBefore("/remote.php/")
        val davBase = if (isDavUrl) url else "$url/remote.php/dav/files/$user"
        val serverConfig = ServerConfig(
            serverRoot = serverRoot,
            davBase = davBase,
            user = user,
            password = server.getString("password"),
            previews = server.optBoolean("previews", !server.optBoolean("plainWebdav", false)),
        )
        val folders = root.optJSONArray("folders")?.let { array ->
            (0 until array.length()).map { i ->
                when (val entry = array.get(i)) {
                    is String -> FolderConfig(entry.trim('/').substringAfterLast('/').ifEmpty { "Alle Dateien" }, entry.trim('/'))
                    is JSONObject -> {
                        val path = entry.getString("path").trim('/')
                        FolderConfig(entry.optString("name").ifBlank { path.substringAfterLast('/').ifEmpty { "Alle Dateien" } }, path)
                    }
                    else -> error("folders[$i]: Text oder Objekt erwartet")
                }
            }
        }.orEmpty().ifEmpty { listOf(FolderConfig("Alle Dateien", "")) }
        return AppConfig(serverConfig, folders)
    }
}
