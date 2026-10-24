package com.galgal.tv

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay

/** How long a Login Flow v2 token stays valid on the server (20 min); afterwards start over. */
private const val LOGIN_TIMEOUT_MS = 20 * 60 * 1000L

/**
 * Sign-in on the TV without typing: shows the Login Flow v2 URL as QR code, the user logs in and
 * grants access on the phone, the TV polls until Nextcloud hands out an app password.
 */
@Composable
fun LoginContent(vm: AppViewModel, onDone: () -> Unit = {}) {
    val serverRoot = vm.configServer?.serverRoot ?: return
    var attempt by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<LoginFlowSession?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val retry = remember { FocusRequester() }

    LaunchedEffect(serverRoot, attempt) {
        session = null
        error = null
        val started = runCatching { Nextcloud.initiateLogin(serverRoot) }
            .onFailure { error = "Anmeldung konnte nicht gestartet werden: ${it.message}" }
            .getOrNull() ?: return@LaunchedEffect
        session = started
        val deadline = System.currentTimeMillis() + LOGIN_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            delay(2000)
            val credentials = runCatching { Nextcloud.pollLogin(started) }.getOrNull() ?: continue
            vm.onLoggedIn(credentials)
            onDone()
            return@LaunchedEffect
        }
        session = null
        error = "Zeit abgelaufen – bitte neu starten."
    }
    LaunchedEffect(Unit) { runCatching { retry.requestFocus() } }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(320.dp).background(Color.White, RoundedCornerShape(16.dp)).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val url = session?.loginUrl
                if (url != null) {
                    val qr = remember(url) { qrBitmap(url, 640).asImageBitmap() }
                    Image(qr, "QR-Code zur Anmeldung", Modifier.fillMaxSize())
                } else if (error == null) {
                    CircularProgressIndicator()
                }
            }
            Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Bei Nextcloud anmelden", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    "1. QR-Code mit dem Handy scannen\n2. Bei $serverRoot anmelden\n3. Zugriff für galgal tv erlauben",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    "Das Passwort wird nur am Handy eingegeben. Der TV erhält ein eigenes App-Passwort, " +
                        "das verschlüsselt gespeichert wird und sich in Nextcloud jederzeit widerrufen lässt.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                session?.loginUrl?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                HeaderButton(Icons.Filled.Refresh, "Neu starten", retry) { attempt++ }
            }
        }
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 0))
    val pixels = IntArray(size * size) { if (matrix[it % size, it / size]) AndroidColor.BLACK else AndroidColor.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
