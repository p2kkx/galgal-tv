package com.galgal.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp

/**
 * An album of the galgal apps (phone/PC): the pictures its file names that this TV can reach through the configured shares, by
 * month like a folder. Pictures that live only on the phone or outside the shares are not shown.
 */
@Composable
fun AlbumContent(vm: AppViewModel, screen: Screen.Album, modifier: Modifier = Modifier) {
    LaunchedEffect(screen.albumId) { vm.loadAlbumMedia(screen.albumId) }
    val listing = vm.albumMedia[screen.albumId] ?: AlbumListing(loading = true)
    val media = remember(listing.media, vm.prefs.newestFirst, vm.prefs.hidden) { vm.albumMediaOf(screen.albumId) }
    val gridEntries = remember(media) { mediaEntries(media) }
    val refreshRequester = remember { FocusRequester() }
    // the live name: the screen object is cached and would keep the name from when it was created
    val title = vm.albums?.firstOrNull { it.id == screen.albumId }?.name ?: screen.title

    fun open(entry: GridEntry) {
        if (entry is MediaEntry) vm.openViewer(media, entry.index, screen)
    }

    fun play(entry: GridEntry?) {
        vm.startSlideshow(media, (entry as? MediaEntry)?.media, screen)
    }

    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    if (listing.media != null) "Album · ${media.size} Medien" + (if (listing.error != null) " · unvollständig, Aktualisieren versucht es erneut" else "") else "Album",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (listing.loading) {
                CircularProgressIndicator(Modifier.size(28.dp))
                Spacer(Modifier.width(16.dp))
            }
            HeaderButton(Icons.Filled.SwapVert, if (vm.prefs.newestFirst) "Neueste zuerst" else "Älteste zuerst") { vm.prefs.toggleNewestFirst() }
            Spacer(Modifier.width(12.dp))
            HeaderButton(Icons.Filled.Slideshow, "Diashow") { play(null) }
            Spacer(Modifier.width(12.dp))
            HeaderButton(Icons.Filled.Refresh, "Aktualisieren", refreshRequester) { vm.refreshAlbum(screen.albumId) }
        }
        when {
            listing.error != null && media.isEmpty() -> Message("Album konnte nicht geladen werden:\n${listing.error}")
            listing.media != null && gridEntries.isEmpty() ->
                Message("In diesem Album ist nichts, was dieser Fernseher anzeigen kann.\n(Bilder erscheinen nur, wenn sie unter einer der Freigaben in der Konfiguration liegen.)")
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
    if (listing.media != null && gridEntries.isEmpty()) {
        LaunchedEffect(Unit) { runCatching { refreshRequester.requestFocus() } }
    }
}
