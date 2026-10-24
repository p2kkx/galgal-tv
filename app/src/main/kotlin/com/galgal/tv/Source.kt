package com.galgal.tv

import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Public share link, view-only is enough. Nextcloud 29+ serves it at `public.php/dav/files/<token>`
 * with Basic auth `anonymous:<password>` (as in `bravia-screensaver`). Each share brings its own
 * `Authorization` header; the app-wide OkHttp interceptor picks it by URL prefix, see
 * [Nextcloud.httpClient].
 */
data class Share(val serverUrl: String, val token: String, val password: String) {
    val id get() = "share:$token"
    val davBase get() = "$serverUrl/public.php/dav/files/$token"
    val auth: String get() = okhttp3.Credentials.basic("anonymous", password)

    private val previewBase get() = "$serverUrl/index.php/apps/files_sharing/publicpreview/$token"

    /** Requests below these URL prefixes get [auth]. */
    val authPrefixes get() = listOf(davBase, previewBase)

    /**
     * Server-rendered preview, only for shares without password: with a password Nextcloud wants a
     * browser session there, refuses Basic auth and counts every refusal for its brute-force
     * protection, which soon throttles the whole TV with HTTP 429 (seen on the real server). Those
     * shares load the originals instead, like the screensaver.
     */
    fun previewUrl(path: String, edge: Int): String? = if (password.isNotEmpty()) null else
        previewBase.toHttpUrl().newBuilder()
            .addQueryParameter("file", "/" + path.trimStart('/'))
            .addQueryParameter("x", edge.toString())
            .addQueryParameter("y", edge.toString())
            .addQueryParameter("a", "1")
            .build().toString()
}
