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
import androidx.compose.material.icons.filled.OpenWith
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
 * OK plays (OK on the playing station stops), long OK or Menu toggles favourite, Menu on a
 * favourite starts moving it (arrows move, OK/Back done). Keeps playing while browsing photos and
 * in the slideshow.
 */
@Composable
fun RadioContent(vm: AppViewModel) {
    val radio = vm.radio
    val favorites = vm.radioFavorites.stations
    val first = remember { FocusRequester() }
    val firstFavorite = remember { FocusRequester() }
    var searching by remember { mutableStateOf(false) }
    /** Favourite currently being moved with the arrow keys. */
    var moving by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        vm.loadRadioPopular()
        // Start on the first favourite (grid items exist only after the first layout pass).
        if (favorites.isNotEmpty()) {
            repeat(10) {
                withFrameNanos { }
                if (runCatching { firstFavorite.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
        runCatching { first.requestFocus() }
    }
    val tiles = TileActions(
        vm = vm,
        moving = moving,
        onMove = { moving = it },
    )

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Radio", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    "OK spielt/stoppt · OK lang: Favorit ★ · Menü auf Favorit: verschieben",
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
            if (favorites.isNotEmpty()) {
                val title = if (moving != null) "★ Favoriten · Pfeile verschieben, OK fertig" else "★ Favoriten"
                section(title, "fav", StationList(favorites.toList()), tiles, firstFavorite)
            }
            vm.radioResults?.let { section("Suche: ${vm.radioQuery}", "search", it, tiles) }
            section("Beliebt in Deutschland", "popular", vm.radioPopular, tiles)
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

/** What a station tile needs besides the station; [moving] is the uuid of the favourite being moved. */
private class TileActions(val vm: AppViewModel, val moving: String?, val onMove: (String?) -> Unit)

private fun LazyGridScope.section(
    title: String,
    key: String,
    list: StationList,
    tiles: TileActions,
    firstRequester: FocusRequester? = null,
) {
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
    val stations = list.stations.orEmpty()
    items(stations, key = { "$key:${it.uuid}" }) { station ->
        StationTile(
            tiles,
            station,
            inFavorites = key == "fav",
            requester = firstRequester?.takeIf { station == stations.first() },
        )
    }
}

@Composable
private fun StationTile(tiles: TileActions, station: RadioStation, inFavorites: Boolean, requester: FocusRequester?) {
    val vm = tiles.vm
    val playing = vm.radio.station?.uuid == station.uuid
    val favorite = station in vm.radioFavorites
    val moving = inFavorites && tiles.moving == station.uuid
    FocusBox(
        onClick = { vm.toggleStation(station) },
        onLongClick = { vm.radioFavorites.toggle(station) },
        requester = requester,
        focusScale = if (moving) 1.1f else 1.04f,
        focusedBackground = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (moving) {
                    // Swallow everything while moving; arrows reorder (3 per grid row).
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.DirectionLeft -> vm.radioFavorites.move(station, -1)
                            Key.DirectionRight -> vm.radioFavorites.move(station, +1)
                            Key.DirectionUp -> vm.radioFavorites.move(station, -3)
                            Key.DirectionDown -> vm.radioFavorites.move(station, +3)
                            // KeyDown: the KeyUp of the Menu press that started moving must not end it.
                            Key.Menu -> tiles.onMove(null)
                        }
                    } else if (event.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back)) {
                        tiles.onMove(null)
                    }
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown || (event.key != Key.Menu && event.key != Key.Info)) {
                    return@onPreviewKeyEvent false
                }
                if (inFavorites && event.key == Key.Menu) tiles.onMove(station.uuid) else vm.radioFavorites.toggle(station)
                true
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
            if (moving) {
                Icon(Icons.Filled.OpenWith, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            } else if (favorite) {
                Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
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
