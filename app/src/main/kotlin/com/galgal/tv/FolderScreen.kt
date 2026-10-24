package com.galgal.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Contents of one WebDAV folder: subfolders first, then photos/videos by month. */
@Composable
fun FolderContent(vm: AppViewModel, screen: Screen.Folder, title: String, modifier: Modifier = Modifier) {
    val path = screen.path
    LaunchedEffect(screen.listingKey) { vm.load(screen) }
    val listing = vm.listings[screen.listingKey] ?: Listing(loading = true)
    val entries = listing.entries.orEmpty()
    val media = remember(entries, vm.prefs.newestFirst, vm.prefs.hidden) { vm.mediaOf(screen.sourceId, entries) }
    val gridEntries = remember(entries, media) {
        entries.filter { it.isDirectory }
            .sortedBy { it.name.lowercase() }
            .map { FolderEntry("dir:${it.path}", it.name, it.path) } + mediaEntries(media)
    }
    val refreshRequester = remember { FocusRequester() }

    fun open(entry: GridEntry) {
        when (entry) {
            is FolderEntry -> vm.push(Screen.Folder(screen.sourceId, entry.path, entry.name))
            is MediaEntry -> vm.openViewer(media, entry.index, screen)
            is HeaderEntry -> Unit
        }
    }

    fun play(entry: GridEntry?) {
        when (entry) {
            is FolderEntry -> vm.startFolderSlideshow(screen.sourceId, entry.path, screen)
            is MediaEntry -> vm.startSlideshow(media, entry.media, screen)
            else -> vm.startFolderSlideshow(screen.sourceId, path, screen)
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    buildString {
                        append("/").append(path)
                        if (listing.entries != null) {
                            append(" · ${media.size} Medien")
                            val folders = entries.count { it.isDirectory }
                            if (folders > 0) append(" · $folders Ordner")
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (listing.loading || vm.preparing != null) {
                CircularProgressIndicator(Modifier.size(28.dp))
                Spacer(Modifier.width(16.dp))
            }
            HeaderButton(Icons.Filled.SwapVert, if (vm.prefs.newestFirst) "Neueste zuerst" else "Älteste zuerst") { vm.prefs.toggleNewestFirst() }
            Spacer(Modifier.width(12.dp))
            HeaderButton(Icons.Filled.Slideshow, if (vm.preparing == screen.listingKey) "Wird vorbereitet…" else "Diashow") { play(null) }
            Spacer(Modifier.width(12.dp))
            HeaderButton(Icons.Filled.Refresh, "Aktualisieren", refreshRequester) { vm.load(screen, force = true) }
        }
        when {
            listing.error != null && entries.isEmpty() -> Message("Ordner konnte nicht geladen werden:\n${listing.error}")
            listing.entries != null && gridEntries.isEmpty() -> Message("Dieser Ordner ist leer.")
            else -> TvGrid(
                entries = gridEntries,
                screen = screen,
                columns = vm.prefs.columns,
                onClick = ::open,
                onPlay = ::play,
                modifier = Modifier.weight(1f),
            )
        }
    }
    if (listing.entries != null && gridEntries.isEmpty()) {
        LaunchedEffect(Unit) { runCatching { refreshRequester.requestFocus() } }
    }
}

@Composable
fun HeaderButton(icon: ImageVector, label: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        requester = requester,
        shape = RoundedCornerShape(50),
        focusedBackground = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onBackground)
            Text(label, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
