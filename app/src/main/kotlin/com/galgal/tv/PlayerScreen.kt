package com.galgal.tv

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/** Full-screen video, streamed from WebDAV. Media3's controller handles D-pad and media keys itself. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(media: Media, radio: RadioPlayer, onClose: () -> Unit) {
    val context = LocalContext.current
    val currentOnClose = rememberUpdatedState(onClose)
    val player = remember(media.key) {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf("Authorization" to media.playAuth))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(media.playUri))
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) currentOnClose.value()
            }
        }
        player.addListener(listener)
        radio.pauseForVideo()
        onDispose {
            player.removeListener(listener)
            player.release()
            radio.resumeAfterVideo()
        }
    }
    BackHandler(onBack = onClose)
    AndroidView(
        factory = {
            PlayerView(it).apply {
                this.player = player
                useController = true
                controllerShowTimeoutMs = 3000
                keepScreenOn = true
                isFocusable = true
                isFocusableInTouchMode = true
                post { requestFocus() }
            }
        },
        modifier = Modifier.fillMaxSize().background(Color.Black),
    )
}
