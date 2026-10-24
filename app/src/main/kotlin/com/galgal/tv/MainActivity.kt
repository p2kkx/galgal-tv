package com.galgal.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GalgalTvTheme(vm.prefs.theme) { App(vm) }
        }
    }

    /** Radio only plays while galgal tv is on screen – it must not talk over other apps. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.radio.stop()
    }
}

private val Purple = Color(0xFF8849DC)

@Composable
fun GalgalTvTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    val colors = if (dark) {
        darkColorScheme(
            primary = Color(0xFFC9A7FF),
            primaryContainer = Color(0xFF4A2A7A),
            secondaryContainer = Color(0xFF3A2D4F),
            background = Color(0xFF101014),
            surface = Color(0xFF17161C),
            surfaceVariant = Color(0xFF26242E),
        )
    } else {
        lightColorScheme(
            primary = Purple,
            primaryContainer = Color(0xFFE8DAFF),
            secondaryContainer = Color(0xFFE6DDF5),
            background = Color(0xFFF6F4FA),
            surface = Color(0xFFECE8F3),
            surfaceVariant = Color(0xFFE2DDEA),
        )
    }
    MaterialTheme(colorScheme = colors, content = content)
}
