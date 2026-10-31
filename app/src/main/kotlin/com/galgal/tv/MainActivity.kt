package com.galgal.tv

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GalgalTvTheme(vm.prefs.theme) { App(vm) }
        }
        // While the radio plays (or the screen is blacked out for it) the system screensaver must not
        // start: it would push this app to the background and stop the radio. The slideshow below replaces it.
        lifecycleScope.launch {
            snapshotFlow { vm.radio.station != null || vm.screenOff }.collect { keepOn ->
                if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(5_000)
                    if (SystemClock.elapsedRealtime() - lastKeyMillis >= IDLE_SLIDESHOW_MILLIS) vm.startIdleSlideshow()
                }
            }
        }
    }

    private var lastKeyMillis = SystemClock.elapsedRealtime()
    private var blueLongPressed = false
    private var yellowLongPressed = false

    /**
     * App-wide keys, before any screen sees them: green = last radio station on/off, red = screen
     * off, blue = save the radio's current song (held: list of saved songs), yellow = hide the
     * selected image (held, on a gallery in the rail: show its hidden images again). While the screen is
     * off every key only turns it back on.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastKeyMillis = SystemClock.elapsedRealtime()
        if (vm.screenOff) {
            if (event.action == KeyEvent.ACTION_UP) setScreenOff(false)
            return true
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_PROG_GREEN -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) vm.toggleLastRadio()
                return true
            }
            KeyEvent.KEYCODE_PROG_BLUE -> {
                // Held keys repeat KeyDown; the first repeat counts as a long press.
                when {
                    event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 -> blueLongPressed = false
                    event.action == KeyEvent.ACTION_DOWN && !blueLongPressed -> {
                        blueLongPressed = true
                        vm.showSavedSongs()
                    }
                    event.action == KeyEvent.ACTION_UP && !blueLongPressed -> vm.saveCurrentSong()
                }
                return true
            }
            KeyEvent.KEYCODE_PROG_YELLOW -> {
                when {
                    event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 -> yellowLongPressed = false
                    event.action == KeyEvent.ACTION_DOWN && !yellowLongPressed -> {
                        yellowLongPressed = true
                        vm.unhideGallery()
                    }
                    event.action == KeyEvent.ACTION_UP && !yellowLongPressed -> vm.hideFocused()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                // Radio on, in the viewer / slideshow: these keys change the favourite. Elsewhere (e.g. the
                // grid, where they turn pages) they keep their normal job.
                if (vm.radio.station == null || vm.stack.lastOrNull() !is Screen.Viewer) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    val forward = event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                    vm.switchFavorite(if (forward) +1 else -1)
                }
                return true
            }
            KeyEvent.KEYCODE_PROG_RED -> {
                // Switch off on key up, so that very key's up event doesn't wake it again.
                if (event.action == KeyEvent.ACTION_UP) setScreenOff(true)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun setScreenOff(off: Boolean) {
        vm.screenOff = off
        window.attributes = window.attributes.apply {
            // Backlight down where the TV honours it; the black overlay in App does the rest.
            screenBrightness = if (off) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    /** Radio only plays while galgal tv is on screen – it must not talk over other apps. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            vm.radio.stop()
            setScreenOff(false)
        }
    }
}

/** Radio playing, no key for this long: random slideshow. */
private const val IDLE_SLIDESHOW_MILLIS = 2 * 60 * 1000L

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
