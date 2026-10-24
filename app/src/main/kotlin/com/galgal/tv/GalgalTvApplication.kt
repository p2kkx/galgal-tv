package com.galgal.tv

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import okio.Path.Companion.toOkioPath

class GalgalTvApplication : Application(), SingletonImageLoader.Factory {
    val prefs by lazy { Prefs(this) }
    val radio by lazy { RadioPlayer(this) }
    val radioFavorites by lazy { RadioFavorites(this) }
    val savedSongs by lazy { SavedSongs(this) }

    /** Current config file state; reloaded from the settings screen. */
    var config by mutableStateOf<ConfigState?>(null)

    val shares: List<Share> get() = (config as? ConfigState.Loaded)?.config?.shares.orEmpty()
    val httpClient by lazy { Nextcloud.httpClient { shares } }

    override fun onCreate() {
        super.onCreate()
        reloadConfig()
    }

    fun reloadConfig() {
        config = ConfigLoader.load(this)
        (config as? ConfigState.Loaded)?.let { prefs.applyDefaults(it.config.defaults) }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { httpClient }))
            add(VideoFrameDecoder.Factory())
            if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache").toOkioPath())
                .maxSizeBytes(1024L * 1024 * 1024)
                .build()
        }
        .crossfade(true)
        .build()
}
