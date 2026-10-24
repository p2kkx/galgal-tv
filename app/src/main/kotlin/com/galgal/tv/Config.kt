package com.galgal.tv

import android.content.Context
import java.io.File
import org.json.JSONObject

/**
 * Which server and which folders to show. Deliberately a file, not TV settings: typing a URL
 * with a remote is painful, and the folder list is set up once. The login itself happens on the
 * TV (Nextcloud Login Flow v2, QR code → phone), so no password has to live in this file; see
 * [CredentialStore]. Everything the viewer may want to change on the couch (theme, slideshow,
 * grid size) lives in [Prefs].
 *
 * Looked up in order (first existing wins):
 * 1. `/sdcard/Android/data/com.galgal.tv/files/galgal-tv.json` (`adb push` target, see README)
 * 2. `filesDir/galgal-tv.json` (internal, e.g. via `adb shell run-as`)
 */
data class AppConfig(val server: ConfigServer, val folders: List<FolderConfig>)

data class FolderConfig(val name: String, val path: String)

data class ConfigServer(
    /** Server root, e.g. `https://cloud.example.com` – auth is added to every request below it. */
    val serverRoot: String,
    /** Full WebDAV root if given in the file; otherwise derived from the login name. */
    val davUrl: String?,
    val previews: Boolean,
    /**
     * Only for plain WebDAV servers without Login Flow – Nextcloud users log in on the TV instead,
     * which keeps the password out of this plaintext file.
     */
    val user: String?,
    val password: String?,
) {
    fun resolve(credentials: Credentials): ServerConfig = ServerConfig(
        serverRoot = serverRoot,
        davBase = davUrl ?: "$serverRoot/remote.php/dav/files/${credentials.user}",
        user = credentials.user,
        password = credentials.password,
        previews = previews,
    )

    val fileCredentials: Credentials?
        get() = if (user != null && password != null) Credentials(user, password) else null
}

data class Credentials(val user: String, val password: String)

/** Effective server access: config + credentials (from the TV login or the file). */
data class ServerConfig(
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
        val plainWebdav = server.optBoolean("plainWebdav", false)
        // Nextcloud base URL → standard user files endpoint; a full WebDAV URL is taken as is.
        val isDavUrl = "/remote.php/" in url || plainWebdav
        val serverConfig = ConfigServer(
            serverRoot = url.substringBefore("/remote.php/"),
            davUrl = if (isDavUrl) url else null,
            previews = server.optBoolean("previews", !plainWebdav),
            user = server.optString("user").ifBlank { null },
            password = server.optString("password").ifBlank { null },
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
