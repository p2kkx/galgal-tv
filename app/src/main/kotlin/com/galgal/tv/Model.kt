package com.galgal.tv

/**
 * One photo or video on the WebDAV server. [thumb]/[full] are HTTP URLs loaded by Coil; they get
 * their auth header from the app-wide OkHttp interceptor, see [Nextcloud.httpClient].
 */
data class Media(
    val key: String,
    val name: String,
    val isVideo: Boolean,
    val thumb: Any,
    /** Loaded instead when [thumb] fails (e.g. a password share refusing server previews). */
    val thumbFallback: Any? = null,
    val full: Any,
    val dateMillis: Long,
    val width: Int,
    val height: Int,
    val size: Long,
    val path: String,
    /** URL handed to ExoPlayer for videos. */
    val playUri: String,
    /** `Authorization` header for [playUri]. */
    val playAuth: String,
)
