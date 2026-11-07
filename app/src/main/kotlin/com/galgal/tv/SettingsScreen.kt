package com.galgal.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val EXAMPLE_CONFIG = """shares:
  - url: https://cloud.example.com/s/AbC123
    password: "geheim"
    name: Familie
  - url: https://cloud.example.com/s/XyZ789
    folders: [Urlaub, Wandern]
intervalSeconds: 30"""

/**
 * On-TV settings: look & feel and slideshow. The shares are only shown here – they are edited in
 * the config file (see [AppConfig]).
 */
@Composable
fun SettingsContent(vm: AppViewModel, screen: Screen) {
    val prefs = vm.prefs
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    LazyColumn(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.widthIn(max = 760.dp),
    ) {
        item { Text("Einstellungen", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground) }

        item { Section("Darstellung") }
        item { SettingRow("Design", prefs.theme.label, first) { prefs.cycleTheme() } }
        item { SettingRow("Kacheln pro Zeile", prefs.columns.toString()) { prefs.cycleColumns() } }
        item { SettingRow("Sortierung", if (prefs.newestFirst) "Neueste zuerst" else "Älteste zuerst") { prefs.toggleNewestFirst() } }

        item { Section("Diashow") }
        item { SettingRow("Anzeigedauer", "${prefs.slideshowSeconds} s") { prefs.cycleSlideshowSeconds() } }
        item { SettingRow("Start after inactivity (radio)", if (prefs.idleSlideshowMinutes == 0) "Off" else "${prefs.idleSlideshowMinutes} min") { prefs.cycleIdleSlideshowMinutes() } }
        item { SettingRow("Reihenfolge", if (prefs.shuffle) "Zufällig" else "Wie im Ordner") { prefs.toggleShuffle() } }
        item { SettingRow("Unterordner einbeziehen", if (prefs.slideshowRecursive) "Ja" else "Nein") { prefs.toggleSlideshowRecursive() } }
        item { SettingRow("Bildausschnitt", if (prefs.zoomPan) "Zoomen & schwenken" else "Ganzes Bild") { prefs.toggleZoomPan() } }
        item { SettingRow("Zoom mit Tasten 1–9", "${prefs.digitZoomPercent} %") { prefs.cycleDigitZoom() } }
        item { SettingRow("Uhrzeit anzeigen", if (prefs.showClock) "Ja" else "Nein") { prefs.toggleShowClock() } }
        item { SettingRow("Radio-Info anzeigen", if (prefs.showRadioInfo) "Ja" else "Nein") { prefs.toggleShowRadioInfo() } }

        item { Section("Freigaben (Konfigurationsdatei)") }
        item { ConfigStatus(vm, vm.config) }
        item { SettingRow("Konfiguration neu laden", "") { vm.reloadConfig() } }
        item {
            SettingRow("Bild-Cache leeren", "") {
                scope.launch {
                    val loader = SingletonImageLoader.get(context)
                    loader.memoryCache?.clear()
                    withContext(Dispatchers.IO) { loader.diskCache?.clear() }
                }
            }
        }
        item {
            Text(
                "galgal tv ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingRow(label: String, value: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        requester = requester,
        focusScale = 1.02f,
        focusedBackground = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ConfigStatus(vm: AppViewModel, state: ConfigState?) {
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        when (state) {
            is ConfigState.Loaded -> {
                state.config.roots.forEach { root ->
                    val share = state.config.shares.first { it.id == root.sourceId }
                    Text(
                        "${vm.rootLabel(root)}: ${share.serverUrl.substringAfter("://")}/s/${share.token}" +
                            (if (root.path.isNotEmpty()) " › ${root.path}" else "") +
                            (if (share.password.isNotEmpty()) " 🔒" else ""),
                        color = color,
                    )
                }
                state.config.collectionsProblem?.let { Text("Alben ignoriert: $it", color = MaterialTheme.colorScheme.error) }
                state.config.collections?.let { c ->
                    val problem = vm.albumsError
                    Text(
                        "Alben: ${c.serverUrl.substringAfter("://")}/s/${c.token}" + (if (c.password.isNotEmpty()) " 🔒" else "") + " · " + when {
                            problem != null -> "Fehler: $problem"
                            vm.albumsLoading -> "wird geladen …"
                            else -> "${vm.albums?.size ?: 0} Alben"
                        },
                        color = if (problem != null) MaterialTheme.colorScheme.error else color,
                    )
                }
                Text("Quelle: ${state.origin}", color = color, style = mono)
                Text("Überschreiben: adb push $CONFIG_FILE_NAME ${ConfigLoader.pushTarget(LocalContext.current).absolutePath}", color = color, style = mono)
            }
            is ConfigState.Missing -> {
                Text("Keine Konfigurationsdatei gefunden.", color = MaterialTheme.colorScheme.error)
                Text("Vom Rechner aus anlegen:", color = color)
                Text("adb push $CONFIG_FILE_NAME ${state.expected.absolutePath}", color = color, style = mono)
                Text("Beispiel:", color = color)
                Text(EXAMPLE_CONFIG, color = color, style = mono)
            }
            is ConfigState.Invalid -> {
                Text("Konfigurationsdatei fehlerhaft:", color = MaterialTheme.colorScheme.error)
                Text(state.message, color = color)
                Text("Quelle: ${state.origin}", color = color, style = mono)
                Text("Beispiel:", color = color)
                Text(EXAMPLE_CONFIG, color = color, style = mono)
            }
            null -> Text("…", color = color)
        }
    }
}
