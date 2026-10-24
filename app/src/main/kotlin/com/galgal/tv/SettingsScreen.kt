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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

const val EXAMPLE_CONFIG = """{
  "server": {
    "url": "https://cloud.example.com"
  },
  "folders": [
    { "name": "Kamera", "path": "SofortUpload/Camera" },
    { "name": "Fotos", "path": "Fotos" }
  ]
}"""

/**
 * On-TV settings: look & feel and slideshow. Server and folders are only shown here – they are
 * edited in the config file (see [AppConfig]).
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
        item { SettingRow("Reihenfolge", if (prefs.shuffle) "Zufällig" else "Wie im Ordner") { prefs.toggleShuffle() } }
        item { SettingRow("Unterordner einbeziehen", if (prefs.slideshowRecursive) "Ja" else "Nein") { prefs.toggleSlideshowRecursive() } }
        item { SettingRow("Uhrzeit anzeigen", if (prefs.showClock) "Ja" else "Nein") { prefs.toggleShowClock() } }

        item { Section("Konto") }
        item { AccountRow(vm) }

        item { Section("Server & Ordner (Konfigurationsdatei)") }
        item { ConfigStatus(vm.config) }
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
private fun AccountRow(vm: AppViewModel) {
    val server = vm.server
    val configServer = vm.configServer
    // Two presses: a stray OK on the remote should not sign the TV out.
    var confirm by remember(server) { mutableStateOf(false) }
    // One call site for all states, so the row keeps focus when logging out swaps its label.
    val (label, value, action) = when {
        configServer == null -> Triple("Anmelden", "erst Konfiguration anlegen", {})
        configServer.fileCredentials != null -> Triple("Angemeldet über Konfigurationsdatei", configServer.user.orEmpty(), {})
        server != null -> Triple(
            if (confirm) "Wirklich abmelden? OK drücken" else "Abmelden",
            server.user,
            { if (confirm) vm.logout() else confirm = true },
        )
        else -> Triple("Anmelden", "QR-Code", { vm.push(Screen.Login()) })
    }
    SettingRow(label, value, onClick = action)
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
private fun ConfigStatus(state: ConfigState?) {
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
                val server = state.config.server
                Text("Server: ${server.serverRoot}", color = color)
                Text("Ordner: " + state.config.folders.joinToString { "${it.name} (/${it.path})" }, color = color)
                Text("Datei: ${state.file.absolutePath}", color = color, style = mono)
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
                Text("Datei: ${state.file.absolutePath}", color = color, style = mono)
                Text("Beispiel:", color = color)
                Text(EXAMPLE_CONFIG, color = color, style = mono)
            }
            null -> Text("…", color = color)
        }
    }
}
