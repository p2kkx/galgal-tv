package com.galgal.tv

import android.util.Xml
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser

data class WebDavEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val mimeType: String?,
    val lastModified: Long?,
    /** EXIF `DateTimeOriginal` as indexed by Nextcloud (`nc:metadata-photos-original_date_time`). */
    val takenAt: Long? = null,
)

private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns">
  <d:prop>
    <d:resourcetype/>
    <d:getcontentlength/>
    <d:getcontenttype/>
    <d:getlastmodified/>
    <nc:metadata-photos-original_date_time/>
  </d:prop>
</d:propfind>"""

private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "mkv", "webm", "3gp")
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp")
/** Formats Android decodes itself; everything else is shown via the server-rendered preview. */
private val DIRECT_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

/**
 * Read-only WebDAV access to public share links – folder listing + URLs, the same protocol
 * galgal's `core-webdav` uses (no sync, no uploads).
 */
object Nextcloud {
    private val plainClient = OkHttpClient()

    /**
     * Adds the matching source's auth to every request below one of its URL prefixes (Coil + video
     * + listing).
     */
    fun httpClient(sources: () -> Collection<Share>): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            val match = if (request.header("Authorization") != null) null else sources()
                .flatMap { source -> source.authPrefixes.map { it to source } }
                .filter { (prefix, _) -> url.startsWith(prefix) }
                .maxByOrNull { (prefix, _) -> prefix.length }
                ?.second
            if (match != null) {
                chain.proceed(request.newBuilder().header("Authorization", match.auth).build())
            } else {
                chain.proceed(request)
            }
        }
        .build()

    fun davUrl(source: Share, path: String) = "${source.davBase}/${encodePath(path)}"

    suspend fun listFolder(source: Share, path: String): List<WebDavEntry> = withContext(Dispatchers.IO) {
        val base = source.davBase
        val url = if (path.isBlank()) "$base/" else "$base/${encodePath(path)}/"
        val request = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml".toMediaTypeOrNull()))
            .header("Depth", "1")
            .header("Authorization", source.auth)
            // Required by Nextcloud for non-GET requests on public.php/dav, otherwise 401.
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        plainClient.newCall(request).execute().use { response ->
            check(response.code != 401) { "Zugriff verweigert (Passwort falsch oder Freigabe abgelaufen?)" }
            check(response.code != 404) { "Nicht gefunden (Freigabe gelöscht oder Ordner umbenannt?)" }
            check(response.isSuccessful) { "WebDAV: HTTP ${response.code}" }
            parseMultiStatus(response.body?.string().orEmpty(), java.net.URL(base).path)
                .filterNot { it.path == path.trim('/') }
                .filterNot { it.name.startsWith(".") }
        }
    }

    /** Reads one small text file of a share (an album file); `null` if it cannot be read (gone, no access, network). */
    suspend fun readText(source: Share, path: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(davUrl(source, path))
            .header("Authorization", source.auth)
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        runCatching {
            plainClient.newCall(request).execute().use { response -> if (response.isSuccessful) response.body?.string() else null }
        }.getOrNull()
    }

    /** The share's folder name as Nextcloud shows it (`displayname` of the share root), `null` if unknown. */
    suspend fun displayName(source: Share): String? = withContext(Dispatchers.IO) {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/></d:prop></d:propfind>"""
        val request = Request.Builder()
            .url("${source.davBase}/")
            .method("PROPFIND", body.toRequestBody("application/xml".toMediaTypeOrNull()))
            .header("Depth", "0")
            .header("Authorization", source.auth)
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        runCatching {
            plainClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                parser.setInput(StringReader(response.body?.string().orEmpty()))
                var name: String? = null
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == XmlPullParser.START_TAG && parser.name == "displayname") {
                        name = parser.nextText().trim().ifEmpty { null }
                        break
                    }
                }
                name
            }
        }.getOrNull()
    }

    /**
     * All media below [path] (depth-1 PROPFIND per folder, so it works on servers that refuse
     * `Depth: infinity`). For "slideshow including subfolders"; stops at [limit] items.
     */
    suspend fun listMediaRecursive(source: Share, path: String, limit: Int = 5000): List<WebDavEntry> {
        val result = mutableListOf<WebDavEntry>()
        val queue = ArrayDeque(listOf(path))
        while (queue.isNotEmpty() && result.size < limit) {
            val entries = runCatching { listFolder(source, queue.removeFirst()) }.getOrDefault(emptyList())
            entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }.forEach { queue.addLast(it.path) }
            result += entries.filter(::isMedia)
        }
        return result.take(limit)
    }

    fun isMedia(entry: WebDavEntry): Boolean = !entry.isDirectory && extension(entry.name).let {
        it in VIDEO_EXTENSIONS || it in IMAGE_EXTENSIONS
    }

    fun toMedia(source: Share, entry: WebDavEntry): Media {
        val ext = extension(entry.name)
        val isVideo = ext in VIDEO_EXTENSIONS
        val dav = davUrl(source, entry.path)
        // Videos: galgal's phone app stores a hidden `.thumb_<name>.jpg` sidecar next to each cloud video.
        val sidecar = davUrl(source, entry.path.substringBeforeLast('/', "") + "/.thumb_" + entry.name + ".jpg")
        val preview = if (isVideo) null else source.previewUrl(entry.path, 512)
        return Media(
            key = "${source.id}|${entry.path}",
            name = entry.name,
            isVideo = isVideo,
            thumb = if (isVideo) sidecar else preview ?: dav,
            thumbFallback = if (isVideo || preview == null) null else dav,
            full = when {
                isVideo -> sidecar
                ext in DIRECT_IMAGE_EXTENSIONS -> dav
                else -> source.previewUrl(entry.path, 3840) ?: dav
            },
            dateMillis = MediaDates.smart(entry.takenAt, entry.name, entry.lastModified ?: 0L),
            width = 0,
            height = 0,
            size = entry.size,
            path = entry.path,
            playUri = dav,
            playAuth = source.auth,
        )
    }

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase()

    private fun encodePath(path: String): String =
        path.split('/').filter { it.isNotEmpty() }.joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }

    internal fun parseMultiStatus(xml: String, davPrefix: String): List<WebDavEntry> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        val entries = mutableListOf<WebDavEntry>()
        var href: String? = null
        var isDirectory = false
        var size = 0L
        var mimeType: String? = null
        var lastModified: Long? = null
        var takenAt: Long? = null
        var text = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    text = StringBuilder()
                    when (parser.name) {
                        "response" -> { href = null; isDirectory = false; size = 0L; mimeType = null; lastModified = null; takenAt = null }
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
                    // Unix seconds; 0 or empty when the image has no EXIF date.
                    "metadata-photos-original_date_time" ->
                        takenAt = text.toString().trim().toLongOrNull()?.takeIf { it > 0 }?.times(1000)
                    "response" -> {
                        // A literal '+' in a href is a plus, not a space.
                        val decoded = href?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
                        // Paths are kept relative without leading/trailing slash ("Fotos/Urlaub"), same as in the config.
                        val relative = decoded?.substringAfter(davPrefix, decoded)?.trim('/')
                        if (relative != null) {
                            entries += WebDavEntry(relative, relative.substringAfterLast('/'), isDirectory, size, mimeType, lastModified, takenAt)
                        }
                    }
                }
            }
            event = parser.next()
        }
        return entries
    }
}
