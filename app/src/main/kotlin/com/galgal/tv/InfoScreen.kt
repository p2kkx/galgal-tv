package com.galgal.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

private val Red = Color(0xFFE53935)
private val Green = Color(0xFF43A047)
private val Blue = Color(0xFF1E88E5)
private val Yellow = Color(0xFFFDD835)

/** Key reference: the coloured keys first, then the rest per screen. */
@Composable
fun InfoContent() {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    LazyColumn(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.widthIn(max = 760.dp),
    ) {
        item { Text("Tastenbelegung", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground) }

        item { InfoSection("Farbtasten (überall)") }
        item { KeyRow("Rot", "Bildschirm aus – Radio läuft weiter, jede Taste schaltet wieder an", Red, first) }
        item { KeyRow("Grün", "Zuletzt gehörten Sender starten / Radio stoppen", Green) }
        item { KeyRow("Blau", "Aktuellen Song im Radio merken", Blue) }
        item { KeyRow("Blau lang", "Liste der gemerkten Songs (dort OK lang: Song löschen)", Blue) }
        item { KeyRow("Gelb", "Gewähltes Bild dauerhaft ausblenden (Albenübersicht, Bildansicht, Diashow)", Yellow) }
        item { KeyRow("Gelb lang", "Auf einer Galerie im Menü: ausgeblendete Bilder wieder einblenden", Yellow) }

        item { InfoSection("Bildansicht & Diashow") }
        item { KeyRow("Links / Rechts", "Vorheriges / nächstes Bild") }
        item { KeyRow("Hoch / Runter", "Bild drehen") }
        item { KeyRow("1–9", "In diesen Bildbereich zoomen, 0 zurück") }
        item { KeyRow("CH+ / CH−", "Zoomen") }
        item { KeyRow("Pfeile (gezoomt)", "Bildausschnitt verschieben") }
        item { KeyRow("Play / Pause", "Diashow starten / anhalten") }
        item { KeyRow("OK / Menü", "Bildinfo ein / aus, bei Videos abspielen") }

        item { InfoSection("Albenübersicht") }
        item { KeyRow("CH+ / CH−", "Seitenweise blättern") }
        item { KeyRow("Play", "Diashow ab dem gewählten Bild") }

        item { InfoSection("Radio") }
        item { KeyRow("OK", "Sender abspielen / stoppen") }
        item { KeyRow("OK lang", "Favorit hinzufügen / entfernen") }
        item { KeyRow("Vor / Zurück / Spulen", "Läuft Radio: nächster / vorheriger Favorit (im Bildbetrieb und der Diashow)") }
        item { KeyRow("Menü", "Favorit verschieben (Pfeile, OK beendet)") }
    }
}

@Composable
fun SongsContent(vm: AppViewModel) {
    val songs = vm.savedSongs.songs
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    LazyColumn(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.widthIn(max = 900.dp),
    ) {
        item { Text("Gemerkte Songs", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground) }
        item {
            Text(
                if (songs.isEmpty()) "Noch keine – blaue Taste drücken, während im Radio ein Song läuft." else "OK lang löscht einen Song.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        items(songs, key = { it.savedMillis }) { song ->
            FocusBox(
                onClick = {},
                onLongClick = { vm.savedSongs.remove(song) },
                requester = if (song == songs.first()) first else null,
                focusScale = 1.02f,
                focusedBackground = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${song.station} · ${format.format(Date(song.savedMillis))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
    )
}

/** Focusable so the remote can scroll the page row by row. */
@Composable
private fun KeyRow(key: String, action: String, color: Color? = null, requester: FocusRequester? = null) {
    FocusBox(
        onClick = {},
        requester = requester,
        focusScale = 1.02f,
        focusedBackground = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(200.dp)) {
                if (color != null) {
                    Box(Modifier.size(18.dp).background(color, CircleShape))
                    Spacer(Modifier.width(12.dp))
                }
                Text(key, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(action, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        }
    }
}
