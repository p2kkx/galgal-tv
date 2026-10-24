package com.galgal.tv

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

/**
 * Full-screen viewer. Remote: ◀/▶ previous/next, ▲/▼ rotate (temporary, this session only),
 * OK info overlay (videos: play), ⏯ slideshow on/off, Back closes.
 */
@Composable
fun ViewerScreen(vm: AppViewModel, screen: Screen.Viewer, onClose: () -> Unit) {
    val items = screen.items
    val prefs = vm.prefs
    var index by rememberSaveable { mutableIntStateOf(screen.start) }
    var slideshow by rememberSaveable { mutableStateOf(screen.slideshow) }
    var showInfo by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(if (screen.slideshow) "Diashow läuft · ⏯ Pause" else "◀ ▶ blättern · ▲ ▼ drehen · OK Info · ⏯ Diashow") }
    val focus = remember { FocusRequester() }
    val current = items[index.coerceIn(items.indices)]

    LaunchedEffect(index) { screen.origin.lastFocused = items[index].key }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(3500)
            hint = null
        }
    }
    LaunchedEffect(slideshow, index) {
        if (!slideshow) return@LaunchedEffect
        delay(prefs.slideshowSeconds * 1000L)
        val next = (1..items.size).map { (index + it) % items.size }.firstOrNull { !items[it].isVideo }
        if (next != null) index = next
    }
    val view = LocalView.current
    DisposableEffect(slideshow) {
        view.keepScreenOn = slideshow
        onDispose { view.keepScreenOn = false }
    }

    // Preload the neighbours at screen size so ◀/▶ feels instant.
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    LaunchedEffect(index) {
        val loader = SingletonImageLoader.get(context)
        val width = with(density) { configuration.screenWidthDp.dp.roundToPx() }
        val height = with(density) { configuration.screenHeightDp.dp.roundToPx() }
        listOf(1, -1, 2).map { (index + it).mod(items.size) }.distinct().forEach {
            loader.enqueue(ImageRequest.Builder(context).data(items[it].full).size(width, height).build())
        }
    }

    fun step(delta: Int) {
        index = (index + delta).mod(items.size)
    }

    fun rotate(delta: Int) {
        if (current.isVideo) return
        vm.rotations[current.key] = ((vm.rotations[current.key] ?: 0) + delta).mod(360)
    }

    BackHandler(onBack = onClose)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.MediaPrevious, Key.MediaRewind, Key.ChannelDown -> { step(-1); true }
                    Key.DirectionRight, Key.MediaNext, Key.MediaFastForward, Key.ChannelUp -> { step(+1); true }
                    Key.DirectionUp -> { rotate(90); true }
                    Key.DirectionDown -> { rotate(-90); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (current.isVideo) {
                            slideshow = false
                            vm.push(Screen.Player(current))
                        } else {
                            showInfo = !showInfo
                        }
                        true
                    }
                    Key.Info, Key.Menu -> { showInfo = !showInfo; true }
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.Spacebar -> {
                        slideshow = if (event.key == Key.MediaPause) false else if (event.key == Key.MediaPlay) true else !slideshow
                        hint = if (slideshow) "Diashow ▶ (${prefs.slideshowSeconds} s)" else "Diashow pausiert"
                        true
                    }
                    else -> false
                }
            },
    ) {
        Crossfade(targetState = index, animationSpec = tween(if (slideshow) 900 else 250), label = "viewer") { shown ->
            val media = items[shown]
            RotatedImage(media, vm.rotations[media.key] ?: 0)
        }

        if (current.isVideo) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Filled.PlayArrow,
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(96.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(12.dp),
                )
                Text("OK zum Abspielen", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            }
        }

        if (prefs.showClock && slideshow) {
            Clock(Modifier.align(Alignment.TopEnd).padding(horizontal = 48.dp, vertical = 27.dp))
        }

        AnimatedVisibility(
            visible = showInfo,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            InfoOverlay(current, index, items.size)
        }

        AnimatedVisibility(
            visible = hint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 27.dp),
        ) {
            Text(
                hint.orEmpty(),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun RotatedImage(media: Media, rotation: Int) {
    val animated by animateFloatAsState(rotation.toFloat(), label = "rotation")
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Sideways: lay the image out in the swapped box so it still fills the screen once turned.
        val sideways = rotation % 180 != 0
        val width = if (sideways) maxHeight else maxWidth
        val height = if (sideways) maxWidth else maxHeight
        Box(Modifier.requiredSize(width, height).graphicsLayer { rotationZ = animated }) {
            if (media.thumb != media.full) {
                AsyncImage(media.thumb, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            AsyncImage(media.full, media.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun InfoOverlay(media: Media, index: Int, count: Int) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
            .padding(horizontal = 48.dp, vertical = 27.dp)
            .padding(top = 48.dp),
    ) {
        Text(media.name, color = Color.White, style = MaterialTheme.typography.headlineSmall)
        val details = buildList {
            if (media.dateMillis > 0) add(DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(media.dateMillis)))
            if (media.size > 0) add(Formatter.formatShortFileSize(context, media.size))
            add("${index + 1} / $count")
        }
        Text(details.joinToString("  ·  "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.titleMedium)
        Text("/" + media.path.trimStart('/'), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Clock(modifier: Modifier = Modifier) {
    val time by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000 * (60 - (value / 1000) % 60))
        }
    }
    Text(
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time)),
        color = Color.White,
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 4.dp),
    )
}
