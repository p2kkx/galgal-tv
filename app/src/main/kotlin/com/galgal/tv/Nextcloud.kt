package com.galgal.tv

import android.util.Xml
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

data class LoginFlowSession(val loginUrl: String, val pollEndpoint: String, val pollToken: String)

data class WebDavEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val mimeType: String?,
    val lastModified: Long?,
)

private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:resourcetype/>
    <d:getcontentlength/>
    <d:getcontenttype/>
    <d:getlastmodified/>
  </d:prop>
</d:propfind>"""

private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "mkv", "webm", "3gp")
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp")
/** Formats Android decodes itself; everything else is shown via the server-rendered preview. */
private val DIRECT_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

/**
 * Read-only WebDAV/Nextcloud access for the TV app – folder listing + URLs, the same protocol
 * galgal's `core-webdav` uses (no sync, no uploads), plus Login Flow v2 for signing in on the TV.
 */
object Nextcloud {
    private val plainClient = OkHttpClient()

    /** Adds basic auth to every request that targets the connected server (Coil + listing). */
    fun httpClient(server: () -> ServerConfig?): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val account = server()
            if (account != null && request.header("Authorization") == null &&
                request.url.toString().startsWith(account.serverRoot)
            ) {
                chain.proceed(request.newBuilder().header("Authorization", auth(account)).build())
            } else {
                chain.proceed(request)
            }
        }
        .build()

    fun auth(account: ServerConfig): String = okhttp3.Credentials.basic(account.user, account.password)

    fun davUrl(account: ServerConfig, path: String) = "${account.davBase}/${encodePath(path)}"

    fun previewUrl(account: ServerConfig, path: String, edge: Int): String =
        "${account.serverRoot}/index.php/core/preview.png".toHttpUrl().newBuilder()
            .addQueryParameter("file", "/" + path.trimStart('/'))
            .addQueryParameter("x", edge.toString())
            .addQueryParameter("y", edge.toString())
            .addQueryParameter("a", "1")
            .build().toString()

    suspend fun listFolder(account: ServerConfig, path: String): List<WebDavEntry> = withContext(Dispatchers.IO) {
        val base = account.davBase
        val url = if (path.isBlank()) "$base/" else "$base/${encodePath(path)}/"
        val request = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml".toMediaTypeOrNull()))
            .header("Depth", "1")
            .header("Authorization", auth(account))
            .build()
        plainClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "WebDAV: HTTP ${response.code}" }
            parseMultiStatus(response.body?.string().orEmpty(), base.substringAfter(account.serverRoot))
                .filterNot { it.path == path.trim('/') }
                .filterNot { it.name.startsWith(".") }
        }
    }

    /**
     * All media below [path] (depth-1 PROPFIND per folder, so it works on servers that refuse
     * `Depth: infinity`). For "slideshow including subfolders"; stops at [limit] items.
     */
    suspend fun listMediaRecursive(account: ServerConfig, path: String, limit: Int = 5000): List<WebDavEntry> {
        val result = mutableListOf<WebDavEntry>()
        val queue = ArrayDeque(listOf(path))
        while (queue.isNotEmpty() && result.size < limit) {
            val entries = runCatching { listFolder(account, queue.removeFirst()) }.getOrDefault(emptyList())
            entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }.forEach { queue.addLast(it.path) }
            result += entries.filter(::isMedia)
        }
        return result.take(limit)
    }

    fun isMedia(entry: WebDavEntry): Boolean = !entry.isDirectory && extension(entry.name).let {
        it in VIDEO_EXTENSIONS || it in IMAGE_EXTENSIONS
    }

    fun toMedia(account: ServerConfig, entry: WebDavEntry): Media {
        val ext = extension(entry.name)
        val isVideo = ext in VIDEO_EXTENSIONS
        val dav = davUrl(account, entry.path)
        // Videos: galgal's phone app stores a hidden `.thumb_<name>.jpg` sidecar next to each cloud video.
        val sidecar = entry.path.substringBeforeLast('/', "") + "/.thumb_" + entry.name + ".jpg"
        return Media(
            key = "nc:${entry.path}",
            name = entry.name,
            isVideo = isVideo,
            thumb = when {
                isVideo -> davUrl(account, sidecar)
                account.previews -> previewUrl(account, entry.path, 512)
                else -> dav
            },
            full = when {
                isVideo -> davUrl(account, sidecar)
                ext in DIRECT_IMAGE_EXTENSIONS || !account.previews -> dav
                else -> previewUrl(account, entry.path, 3840)
            },
            dateMillis = entry.lastModified ?: 0L,
            width = 0,
            height = 0,
            size = entry.size,
            path = entry.path,
            playUri = dav,
            playAuth = auth(account),
        )
    }

    /** Login Flow v2, step 1: the URL to open (QR code on the TV, login on the phone). */
    suspend fun initiateLogin(serverRoot: String): LoginFlowSession = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$serverRoot/index.php/login/v2")
            .post(FormBody.Builder().build())
            .build()
        plainClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code} – stimmt die Server-Adresse in der Konfiguration?" }
            val body = JSONObject(response.body?.string().orEmpty())
            val poll = body.getJSONObject("poll")
            LoginFlowSession(body.getString("login"), poll.getString("endpoint"), poll.getString("token"))
        }
    }

    /** Login Flow v2, step 2: `null` = not finished yet, otherwise login name + app password. */
    suspend fun pollLogin(session: LoginFlowSession): Credentials? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(session.pollEndpoint)
            .post(FormBody.Builder().add("token", session.pollToken).build())
            .build()
        plainClient.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> error("HTTP ${response.code}")
                else -> {
                    val body = JSONObject(response.body?.string().orEmpty())
                    Credentials(body.getString("loginName"), body.getString("appPassword"))
                }
            }
        }
    }

    /** Logout: deletes the app password on the server too (best effort, it may already be revoked). */
    suspend fun revokeAppPassword(account: ServerConfig) = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("${account.serverRoot}/ocs/v2.php/core/apppassword")
                .delete()
                .header("OCS-APIRequest", "true")
                .header("Authorization", auth(account))
                .build()
            plainClient.newCall(request).execute().close()
        }
    }

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase()

    private fun encodePath(path: String): String =
        path.split('/').filter { it.isNotEmpty() }.joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }

    private fun parseMultiStatus(xml: String, davPrefix: String): List<WebDavEntry> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        val entries = mutableListOf<WebDavEntry>()
        var href: String? = null
        var isDirectory = false
        var size = 0L
        var mimeType: String? = null
        var lastModified: Long? = null
        var text = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    text = StringBuilder()
                    when (parser.name) {
                        "response" -> { href = null; isDirectory = false; size = 0L; mimeType = null; lastModified = null }
                        "collection" -> isDirectory = true
                    }
                }
                XmlPullParser.TEXT -> text.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "href" -> href = text.toString().trim()
                    "getcontentlength" -> size = text.toString().trim().toLongOrNull() ?: 0L
                    "getcontenttype" -> mimeType = text.toString().trim().ifBlank { null }
                    "getlastmodified" -> lastModified = runCatching {
                        java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
                            .parse(text.toString().trim())?.time
                    }.getOrNull()
                    "response" -> {
                        val decoded = href?.let { URLDecoder.decode(it, "UTF-8") }
                        // Paths are kept relative without leading/trailing slash ("Fotos/Urlaub"), same as in the config.
                        val relative = decoded?.substringAfter(davPrefix, decoded)?.trim('/')
                        if (relative != null) {
                            entries += WebDavEntry(relative, relative.substringAfterLast('/'), isDirectory, size, mimeType, lastModified)
                        }
                    }
                }
            }
            event = parser.next()
        }
        return entries
    }
}
