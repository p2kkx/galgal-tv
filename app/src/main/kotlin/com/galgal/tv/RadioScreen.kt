package com.galgal.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.withFrameNanos
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Internet radio from radio-browser.info: favourites, search, most played German stations.
 * OK plays (OK on the playing station stops), Menu/Info toggles favourite. Keeps playing while
 * browsing photos and in the slideshow.
 */
@Composable
fun RadioContent(vm: AppViewModel) {
    val radio = vm.radio
    val favorites = vm.radioFavorites.stations
    val first = remember { FocusRequester() }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.loadRadioPopular()
        runCatching { first.requestFocus() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Radio", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    "OK spielt/stoppt · OK lange drücken (oder Menü): Favorit ★",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (radio.station != null) {
                HeaderButton(Icons.Filled.Stop, "Stopp") { radio.stop() }
                Spacer(Modifier.width(12.dp))
            }
            HeaderButton(Icons.Filled.Search, vm.radioQuery.ifBlank { "Suchen" }, first) { searching = true }
        }
        radio.station?.let { NowPlaying(vm, it) }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            if (favorites.isNotEmpty()) section("★ Favoriten", "fav", StationList(favorites.toList()), vm)
            vm.radioResults?.let { section("Suche: ${vm.radioQuery}", "search", it, vm) }
            section("Beliebt in Deutschland", "popular", vm.radioPopular, vm)
        }
    }

    if (searching) {
        SearchDialog(
            initial = vm.radioQuery,
            onDismiss = { searching = false },
            onQuery = {
                vm.radioQuery = it
                vm.searchRadio(it)
            },
        )
    }
}

private fun LazyGridScope.section(title: String, key: String, list: StationList, vm: AppViewModel) {
    item(key = "h:$key", span = { GridItemSpan(maxLineSpan) }) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (list.loading) {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(Modifier.size(18.dp))
            }
        }
    }
    when {
        list.error != null && list.stations.isNullOrEmpty() -> item(key = "e:$key", span = { GridItemSpan(maxLineSpan) }) {
            Text("Senderliste nicht erreichbar: ${list.error}", color = MaterialTheme.colorScheme.error)
        }
        list.stations?.isEmpty() == true -> item(key = "e:$key", span = { GridItemSpan(maxLineSpan) }) {
            Text("Keine Sender gefunden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    items(list.stations.orEmpty(), key = { "$key:${it.uuid}" }) { StationTile(vm, it) }
}

@Composable
private fun StationTile(vm: AppViewModel, station: RadioStation) {
    val playing = vm.radio.station?.uuid == station.uuid
    val favorite = station in vm.radioFavorites
    FocusBox(
        onClick = { vm.toggleStation(station) },
        onLongClick = { vm.radioFavorites.toggle(station) },
        focusScale = 1.04f,
        focusedBackground = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.Menu || event.key == Key.Info)) {
                    vm.radioFavorites.toggle(station)
                    true
                } else {
                    false
                }
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (playing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(10.dp),
                )
                .padding(10.dp),
        ) {
            StationLogo(station, 52)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    station.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(station.tags.split(',').take(3).joinToString(", "), station.codec.takeIf { station.bitrate > 0 }?.let { "$it ${station.bitrate}k" })
                        .filterNot { it.isNullOrBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (favorite) Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun NowPlaying(vm: AppViewModel, station: RadioStation) {
    val radio = vm.radio
    val favorite = station in vm.radioFavorites
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            .widthIn(max = 900.dp)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        StationLogo(station, 64)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(station.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                radio.error ?: radio.nowPlaying ?: if (radio.buffering) "Verbinde …" else "Läuft",
                style = MaterialTheme.typography.bodyMedium,
                color = if (radio.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HeaderButton(if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder, if (favorite) "Favorit" else "Als Favorit") {
            vm.radioFavorites.toggle(station)
        }
    }
}

@Composable
fun StationLogo(station: RadioStation, sizeDp: Int) {
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Radio, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size((sizeDp / 2).dp))
        if (station.favicon.isNotBlank()) {
            AsyncImage(station.favicon, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Search box with the on-screen keyboard opened right away. Searches while typing (the TV keyboard's
 * action key differs between IMEs, so nothing depends on it); any action key or Back closes it.
 */
@Composable
private fun SearchDialog(initial: String, onDismiss: () -> Unit, onQuery: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(text) {
        if (text == initial) return@LaunchedEffect
        delay(500)
        onQuery(text)
    }
    Dialog(onDismissRequest = onDismiss) {
        // The dialog has its own window: the keyboard controller must come from inside it.
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            repeat(10) {
                withFrameNanos { }
                if (runCatching { focus.requestFocus() }.isSuccess) {
                    delay(100)
                    keyboard?.show()
                    return@LaunchedEffect
                }
            }
        }
        fun submit() {
            onQuery(text)
            onDismiss()
        }
        Column(
            Modifier
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(24.dp)
                .width(520.dp),
        ) {
            Text("Sender suchen (alle Sender weltweit, nach Name)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.size(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text("z. B. SWR3, Klassik, Antenne") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { submit() },
                    onDone = { submit() },
                    onGo = { submit() },
                    onSend = { submit() },
                    onNext = { submit() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onPreviewKeyEvent { event ->
                        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                        if (enter && event.type == KeyEventType.KeyUp) submit()
                        enter
                    },
            )
        }
    }
}
