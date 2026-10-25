package com.galgal.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** TV overscan-safe margins (Android TV design guidelines: 48 dp sides, 27 dp top/bottom). */
private val SafeHorizontal = 48.dp
private val SafeVertical = 27.dp

@Composable
fun App(vm: AppViewModel) {
    val holder = rememberSaveableStateHolder()
    val top = vm.stack.lastOrNull()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (top) {
            null -> holder.SaveableStateProvider("root") { Root(vm, holder) }
            else -> holder.SaveableStateProvider(top.id) {
                fun close() {
                    vm.pop()?.let { holder.removeState(it.id) }
                }
                when (top) {
                    is Screen.Viewer -> ViewerScreen(vm, top, ::close)
                    is Screen.Player -> PlayerScreen(top.media, vm.radio, ::close)
                    is Screen.Folder -> {
                        BackHandler(onBack = ::close)
                        FolderContent(
                            vm,
                            top,
                            top.title,
                            Modifier.padding(horizontal = SafeHorizontal, vertical = SafeVertical),
                        )
                    }
                    is Screen.Album -> {
                        BackHandler(onBack = ::close)
                        AlbumContent(vm, top, Modifier.padding(horizontal = SafeHorizontal, vertical = SafeVertical))
                    }
                    is Screen.Settings, is Screen.Radio, is Screen.Info, is Screen.Songs -> {
                        BackHandler(onBack = ::close)
                        Box(Modifier.padding(horizontal = SafeHorizontal, vertical = SafeVertical)) {
                            when (top) {
                                is Screen.Songs -> SongsContent(vm)
                                is Screen.Info -> InfoContent()
                                else -> SettingsContent(vm, top)
                            }
                        }
                    }
                }
            }
        }
        if (vm.preparing != null) {
            BackHandler { vm.cancelPreparing() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = SafeVertical)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.extraLarge)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text("Diashow wird vorbereitet … (Zurück bricht ab)", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        vm.notice?.let { notice ->
            LaunchedEffect(notice) {
                delay(3000)
                if (vm.notice === notice) vm.notice = null
            }
            Text(
                notice.text,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = SafeVertical)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.extraLarge)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
        if (vm.screenOff) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

/** Left rail (configured shares + settings) and the selected share's content. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
private fun Root(vm: AppViewModel, holder: SaveableStateHolder) {
    val selected = vm.currentRootKey()
    val railRequesters = remember { HashMap<String, FocusRequester>() }
    val railFocused = vm.railFocused
    val railWidth by animateDpAsState(if (railFocused) 292.dp else 84.dp, label = "rail")

    fun requesterFor(key: String) = railRequesters.getOrPut(key) { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { requesterFor(selected).requestFocus() } }
    // Back in the content first jumps to the rail; back in the rail leaves the app.
    BackHandler(enabled = !railFocused) { runCatching { requesterFor(selected).requestFocus() } }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .onFocusChanged { vm.railFocused = it.hasFocus }
                .focusProperties { enter = { requesterFor(selected) } }
                .focusGroup()
                .padding(vertical = SafeVertical, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp, bottom = 20.dp)) {
                Icon(Icons.Filled.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                if (railFocused) {
                    Text(
                        "galgal",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        softWrap = false,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                vm.roots.forEach { root ->
                    RailItem(Icons.Filled.Folder, vm.rootLabel(root), root.key == selected, railFocused, requesterFor(root.key)) {
                        vm.selectedRoot = root.key
                    }
                }
                // Albums of the galgal apps (phone/PC), only with `collections:` in the config and once they are loaded
                vm.albums.orEmpty().forEach { album ->
                    RailItem(Icons.Filled.PhotoAlbum, album.name, album.rootKey == selected, railFocused, requesterFor(album.rootKey)) {
                        vm.selectedRoot = album.rootKey
                    }
                }
            }
            // Bottom row, icons only: side by side when the rail is open, stacked when it is narrow.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                RailIcon(Icons.Filled.Slideshow, vm.preparing == "all", requesterFor("slideshow")) {
                    vm.startAllSlideshow(vm.rootScreen(selected))
                }
                RailIcon(
                    Icons.Filled.Radio,
                    selected == "radio",
                    requesterFor("radio"),
                    playing = vm.radio.station != null,
                ) { vm.selectedRoot = "radio" }
                RailIcon(Icons.Filled.Settings, selected == "settings", requesterFor("settings")) {
                    vm.selectedRoot = "settings"
                }
                RailIcon(Icons.Filled.Info, selected == "info", requesterFor("info")) {
                    vm.selectedRoot = "info"
                }
            }
        }
        Box(Modifier.weight(1f).padding(start = 24.dp, end = SafeHorizontal, top = SafeVertical)) {
            val screen = vm.rootScreen(selected)
            holder.SaveableStateProvider(screen.id) {
                when (screen) {
                    is Screen.Folder -> FolderContent(
                        vm,
                        screen,
                        vm.roots.firstOrNull { it.key == selected }?.let(vm::rootLabel) ?: screen.title,
                    )
                    is Screen.Album -> AlbumContent(vm, screen)
                    is Screen.Radio -> RadioContent(vm)
                    is Screen.Info -> InfoContent()
                    else -> SettingsContent(vm, screen)
                }
            }
        }
    }
}

@Composable
private fun RailIcon(
    icon: ImageVector,
    selected: Boolean,
    requester: FocusRequester,
    playing: Boolean = false,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        requester = requester,
        focusScale = 1.08f,
        focusedBackground = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Box(
            Modifier
                .background(if (selected && !it) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                .padding(16.dp),
        ) {
            Icon(
                icon,
                null,
                tint = if (selected || playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun RailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    expanded: Boolean,
    requester: FocusRequester,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        requester = requester,
        focusScale = 1.03f,
        focusedBackground = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected && !it) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(
                icon,
                null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
            if (expanded) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    }
}
