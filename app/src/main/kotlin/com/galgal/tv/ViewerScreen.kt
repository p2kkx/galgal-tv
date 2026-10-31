package com.galgal.tv

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.text.DateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.mutableFloatStateOf

/**
 * Full-screen viewer. Remote: ◀/▶ previous/next, ▲/▼ rotate (temporary, this session only),
 * OK info overlay (videos: play), ⏯ slideshow on/off, 1–9 zoom into that part of the image
 * (1 top left … 9 bottom right), CH+/CH− zoom in/out (unzoomed: CH+ zooms into the middle),
 * while zoomed ◀▶▲▼ move the visible part, 0 or Back zooms out, Back closes.
 */
@Composable
fun ViewerScreen(vm: AppViewModel, screen: Screen.Viewer, onClose: () -> Unit) {
    val prefs = vm.prefs
    val items = remember(prefs.hidden) { screen.items.filterNot { it.key in prefs.hidden } }
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    var index by rememberSaveable { mutableIntStateOf(screen.start) }
    var slideshow by rememberSaveable { mutableStateOf(screen.slideshow) }
    var showInfo by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(if (screen.slideshow) "Diashow läuft · ⏯ Pause" else "◀ ▶ blättern · ▲ ▼ drehen · OK Info · ⏯ Diashow") }
    val focus = remember { FocusRequester() }
    val current = items[index.coerceIn(items.indices)]
    /** Number key 1–9 the image is zoomed to, null = whole image; reset on every image change. */
    var zoomCell by remember { mutableStateOf<Int?>(null) }
    var zoomFactor by remember { mutableFloatStateOf(prefs.digitZoomPercent / 100f) }
    /** Point of the shown image (0..1 each axis) that stays in place when zooming; moved by the D-pad. */
    var pivot by remember { mutableStateOf(cellPivot(5)) }
    LaunchedEffect(index) {
        zoomCell = null
        zoomFactor = prefs.digitZoomPercent / 100f
    }

    // Hiding the current image (yellow) shows the next one in its place; at the end the previous.
    LaunchedEffect(items.size) { index = index.coerceIn(items.indices) }
    LaunchedEffect(current.key) {
        screen.currentKey = current.key
        screen.origin.lastFocused = current.key
    }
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

    BackHandler { if (zoomCell != null) zoomCell = null else onClose() }

    fun zoomTo(cell: Int) {
        if (current.isVideo) return
        if (zoomCell == cell && pivot == cellPivot(cell)) {
            zoomCell = null
            return
        }
        if (zoomCell == null) zoomFactor = prefs.digitZoomPercent / 100f
        zoomCell = cell
        pivot = cellPivot(cell)
        hint = (if (slideshow) "Diashow pausiert · " else "") + "Zoom ${(zoomFactor * 100).roundToInt()} % · ◀▶▲▼ verschieben · CH+/CH− ändern · 0 zurück"
        slideshow = false
    }

    /** CH+/CH−: always zoom. Unzoomed, CH+ zooms into the middle; CH− below ~100 % zooms out. */
    fun changeZoom(delta: Float) {
        if (zoomCell == null) {
            if (delta > 0) zoomTo(5)
            return
        }
        if (zoomFactor + delta < 1.1f) {
            zoomCell = null
            return
        }
        zoomFactor = (zoomFactor + delta).coerceAtMost(5f)
        hint = "Zoom ${(zoomFactor * 100).roundToInt()} %"
    }

    /**
     * D-pad while zoomed: shift the visible part by about a third of the screen. Moving the pivot
     * by d moves the view by d·(1 − 1/zoom) of the image, and 0..1 keeps it inside the image.
     */
    fun pan(dx: Int, dy: Int) {
        val step = 1f / (3f * (zoomFactor - 1f))
        pivot = Offset((pivot.x + dx * step).coerceIn(0f, 1f), (pivot.y + dy * step).coerceIn(0f, 1f))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                digitOf(event.key)?.let { digit ->
                    if (digit == 0) zoomCell = null else zoomTo(digit)
                    return@onKeyEvent true
                }
                when (event.key) {
                    Key.ChannelUp, Key.PageUp, Key.Plus, Key.NumPadAdd -> { changeZoom(+0.25f); true }
                    Key.ChannelDown, Key.PageDown, Key.Minus, Key.NumPadSubtract -> { changeZoom(-0.25f); true }
                    Key.DirectionLeft -> { if (zoomCell != null) pan(-1, 0) else step(-1); true }
                    Key.DirectionRight -> { if (zoomCell != null) pan(+1, 0) else step(+1); true }
                    Key.DirectionUp -> { if (zoomCell != null) pan(0, -1) else rotate(90); true }
                    Key.DirectionDown -> { if (zoomCell != null) pan(0, +1) else rotate(-90); true }
                    Key.MediaPrevious, Key.MediaRewind -> { step(-1); true }
                    Key.MediaNext, Key.MediaFastForward -> { step(+1); true }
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
            val media = items.getOrNull(shown) ?: return@Crossfade
            val rotation = vm.rotations[media.key] ?: 0
            RotatedImage(
                media,
                rotation,
                zoomPanMillis = if (slideshow && prefs.zoomPan && rotation == 0 && !media.isVideo) prefs.slideshowSeconds * 1000 else 0,
                zoomCell = if (shown == index) zoomCell else null,
                zoomFactor = zoomFactor,
                pivot = pivot,
            )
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

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 48.dp, vertical = 27.dp),
        ) {
            if (prefs.showClock && slideshow) Clock()
            vm.radio.station?.takeIf { prefs.showRadioInfo }?.let { station ->
                Text(
                    "♪ " + listOfNotNull(station.name, vm.radio.nowPlaying).joinToString(" · "),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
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

/** Share of the interval the whole image is shown before zooming in (screensaver's `zoomTimeRatio`). */
private const val ZOOM_HOLD = 0.25f
/** Share of images that pan from top to bottom; the rest pan the other way. */
private const val TOP_TO_BOTTOM_SHARE = 0.93f

/** Share of the interval the zoom-in itself takes. */
private const val ZOOM_IN = 0.12f

/**
 * One image, fitted to the screen and turned by [rotation]. With [zoomPanMillis] > 0 (slideshow)
 * it plays the screensaver's `zoomScrollFill`: whole image first, then zoom in until it fills the
 * screen and pan over the cropped part once within the interval, so nothing stays unseen.
 */
@Composable
private fun RotatedImage(media: Media, rotation: Int, zoomPanMillis: Int = 0, zoomCell: Int? = null, zoomFactor: Float = 1f, pivot: Offset = cellPivot(5)) {
    val animated by animateFloatAsState(rotation.toFloat(), label = "rotation")
    var intrinsic by remember(media.key) { mutableStateOf(Size.Unspecified) }
    val cellScale by animateFloatAsState(if (zoomCell != null) zoomFactor else 1f, label = "cellZoom")
    val pivotX by animateFloatAsState(pivot.x, label = "pivotX")
    val pivotY by animateFloatAsState(pivot.y, label = "pivotY")
    val progress = remember(media.key) { Animatable(0f) }
    // Pan direction per image: top to bottom (1) in 93 % of the cases, the other way round in 7 %.
    val direction = remember(media.key) { if (Random.nextFloat() < TOP_TO_BOTTOM_SHARE) 1f else -1f }
    LaunchedEffect(media.key, zoomPanMillis, intrinsic) {
        progress.snapTo(0f)
        if (zoomPanMillis > 0 && intrinsic.isSpecified) {
            progress.animateTo(1f, tween(zoomPanMillis, easing = LinearEasing))
        }
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                if (cellScale == 1f) return@graphicsLayer
                // Pivot on the shown image (not the screen), so 1 is the image's top left corner
                // even with black bars: scaling around a point keeps that point in place.
                val sideways = rotation % 180 != 0
                var shownW = size.width
                var shownH = size.height
                if (intrinsic.isSpecified && intrinsic.width > 0 && intrinsic.height > 0) {
                    val iw = if (sideways) intrinsic.height else intrinsic.width
                    val ih = if (sideways) intrinsic.width else intrinsic.height
                    val fit = min(size.width / iw, size.height / ih)
                    shownW = iw * fit
                    shownH = ih * fit
                }
                val px = (size.width - shownW) / 2f + pivotX * shownW
                val py = (size.height - shownH) / 2f + pivotY * shownH
                transformOrigin = TransformOrigin(px / size.width, py / size.height)
                scaleX = cellScale
                scaleY = cellScale
            },
        contentAlignment = Alignment.Center,
    ) {
        // Sideways: lay the image out in the swapped box so it still fills the screen once turned.
        val sideways = rotation % 180 != 0
        val width = if (sideways) maxHeight else maxWidth
        val height = if (sideways) maxWidth else maxHeight
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        Box(
            Modifier
                .requiredSize(width, height)
                .graphicsLayer {
                    rotationZ = animated
                    if (zoomPanMillis > 0 && intrinsic.isSpecified && intrinsic.width > 0 && intrinsic.height > 0) {
                        val fit = min(boxW / intrinsic.width, boxH / intrinsic.height)
                        val fill = max(boxW / intrinsic.width, boxH / intrinsic.height)
                        val zoom = fill / fit
                        if (zoom > 1.05f) {
                            val p = progress.value
                            val zoomT = FastOutSlowInEasing.transform(((p - ZOOM_HOLD) / ZOOM_IN).coerceIn(0f, 1f))
                            val panT = ((p - ZOOM_HOLD) / (1f - ZOOM_HOLD)).coerceIn(0f, 1f)
                            val scale = 1f + (zoom - 1f) * zoomT
                            scaleX = scale
                            scaleY = scale
                            // Overflow of the filled image beyond the screen, panned from one edge to the other.
                            val overflowX = (intrinsic.width * fill - boxW) / 2f
                            val overflowY = (intrinsic.height * fill - boxH) / 2f
                            val offset = direction * (1f - 2f * panT) * zoomT
                            translationX = overflowX * offset
                            translationY = overflowY * offset
                        }
                    }
                },
        ) {
            AsyncImage(media.thumb, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            AsyncImage(
                media.full,
                media.name,
                contentScale = ContentScale.Fit,
                onSuccess = { intrinsic = it.painter.intrinsicSize },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Pivot for number key 1–9: 1 top left, 5 middle, 9 bottom right of the shown image. */
private fun cellPivot(cell: Int) = Offset(((cell - 1) % 3) / 2f, ((cell - 1) / 3) / 2f)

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

/** Number keys of the remote (and a numpad) → 0–9. */
private fun digitOf(key: Key): Int? = when (key) {
    Key.Zero, Key.NumPad0 -> 0
    Key.One, Key.NumPad1 -> 1
    Key.Two, Key.NumPad2 -> 2
    Key.Three, Key.NumPad3 -> 3
    Key.Four, Key.NumPad4 -> 4
    Key.Five, Key.NumPad5 -> 5
    Key.Six, Key.NumPad6 -> 6
    Key.Seven, Key.NumPad7 -> 7
    Key.Eight, Key.NumPad8 -> 8
    Key.Nine, Key.NumPad9 -> 9
    else -> null
}
