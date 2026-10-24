package com.galgal.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

sealed interface GridEntry {
    val key: String
}

data class HeaderEntry(override val key: String, val title: String) : GridEntry
data class FolderEntry(override val key: String, val name: String, val path: String) : GridEntry
data class MediaEntry(override val key: String, val media: Media, val index: Int) : GridEntry

/** Media list → grid entries with a month header before each new month. */
fun mediaEntries(media: List<Media>): List<GridEntry> {
    val format = java.text.SimpleDateFormat("LLLL yyyy", java.util.Locale.getDefault())
    var lastMonth: String? = null
    val result = mutableListOf<GridEntry>()
    media.forEachIndexed { i, m ->
        val month = if (m.dateMillis > 0) format.format(java.util.Date(m.dateMillis)) else "Ohne Datum"
        if (month != lastMonth) {
            result += HeaderEntry("h:$month:$i", month)
            lastMonth = month
        }
        result += MediaEntry(m.key, m, i)
    }
    return result
}

/**
 * D-pad grid of folders + media. Restores focus to [Screen.lastFocused] whenever it is shown
 * (back from viewer/subfolder). Remote shortcuts: CH+/CH−, page keys and ⏪/⏩ jump between
 * month sections, ⏯ starts a slideshow from the focused tile.
 */
@Composable
fun TvGrid(
    entries: List<GridEntry>,
    screen: Screen,
    columns: Int,
    onClick: (GridEntry) -> Unit,
    onPlay: (GridEntry?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyGridState()
    val requesters = remember { HashMap<String, FocusRequester>() }
    val scope = rememberCoroutineScope()

    suspend fun focusKey(key: String) {
        val index = entries.indexOfFirst { it.key == key }
        if (index < 0) return
        if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            state.scrollToItem((index - columns).coerceAtLeast(0))
        }
        repeat(10) {
            withFrameNanos { }
            val requester = requesters[key] ?: return@repeat
            if (runCatching { requester.requestFocus() }.isSuccess) return
        }
    }

    LaunchedEffect(entries.isNotEmpty()) {
        val target = screen.lastFocused?.takeIf { key -> entries.any { it.key == key } }
            ?: entries.firstOrNull { it !is HeaderEntry }?.key
            ?: return@LaunchedEffect
        focusKey(target)
    }

    LaunchedEffect(screen.refocus) {
        if (screen.refocus > 0) screen.lastFocused?.let { focusKey(it) }
    }

    fun jump(direction: Int) {
        val current = entries.indexOfFirst { it.key == screen.lastFocused }.coerceAtLeast(0)
        val headers = entries.indices.filter { entries[it] is HeaderEntry }
        val targetIndex = if (headers.size > 1) {
            val header = if (direction > 0) {
                headers.firstOrNull { it > current }
            } else {
                // Previous section = header before the one the focused tile belongs to.
                val own = headers.lastOrNull { it < current } ?: 0
                headers.lastOrNull { it < own } ?: headers.first()
            } ?: return
            header + 1
        } else {
            (current + direction * columns * 4).coerceIn(entries.indices)
        }
        val target = entries.drop(targetIndex).firstOrNull { it !is HeaderEntry } ?: return
        scope.launch { focusKey(target.key) }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.ChannelDown, Key.PageDown, Key.MediaFastForward, Key.MediaNext -> { jump(+1); true }
                Key.ChannelUp, Key.PageUp, Key.MediaRewind, Key.MediaPrevious -> { jump(-1); true }
                Key.MediaPlayPause, Key.MediaPlay -> {
                    onPlay(entries.firstOrNull { it.key == screen.lastFocused })
                    true
                }
                else -> false
            }
        },
    ) {
        items(
            entries,
            key = { it.key },
            span = { if (it is HeaderEntry) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
            contentType = { it::class },
        ) { entry ->
            when (entry) {
                is HeaderEntry -> Text(
                    entry.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 12.dp, bottom = 0.dp),
                )
                else -> {
                    val requester = remember { FocusRequester() }
                    DisposableEffect(entry.key) {
                        requesters[entry.key] = requester
                        onDispose { if (requesters[entry.key] === requester) requesters.remove(entry.key) }
                    }
                    FocusBox(
                        onClick = { onClick(entry) },
                        requester = requester,
                        onFocused = { screen.lastFocused = entry.key },
                        focusScale = 1.1f,
                    ) {
                        when (entry) {
                            is FolderEntry -> FolderTile(entry.name)
                            is MediaEntry -> MediaTile(entry.media)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderTile(name: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MediaTile(media: Media) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        var failed by remember(media.key) { mutableStateOf(false) }
        var useFallback by remember(media.key) { mutableStateOf(false) }
        AsyncImage(
            model = if (useFallback) media.thumbFallback else media.thumb,
            contentDescription = media.name,
            contentScale = ContentScale.Crop,
            onError = { if (!useFallback && media.thumbFallback != null) useFallback = true else failed = true },
            modifier = Modifier.fillMaxSize(),
        )
        if (failed && !media.isVideo) {
            Icon(
                Icons.Filled.BrokenImage,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(40.dp),
            )
        }
        if (failed || media.isVideo) {
            Text(
                media.name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
        }
        if (media.isVideo) {
            Icon(
                Icons.Filled.PlayArrow,
                null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                    .padding(6.dp),
            )
        }
    }
}
