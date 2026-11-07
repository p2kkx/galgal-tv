package com.galgal.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ThemeMode(val label: String) { Dark("Dunkel"), Light("Hell"), System("System") }

/**
 * On-TV settings (theme, slideshow, grid), adjustable with the remote. Shares come from the config
 * file instead, see [AppConfig]; its slideshow keys only seed the values here ([applyDefaults]).
 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("galgal_tv", Context.MODE_PRIVATE)

    var theme by mutableStateOf(ThemeMode.entries.getOrElse(sp.getInt("theme", 0)) { ThemeMode.Dark })
        private set
    var columns by mutableIntStateOf(sp.getInt("columns", 5))
        private set
    var slideshowSeconds by mutableIntStateOf(sp.getInt("slideshow_seconds", 8))
        private set
    /** Minutes without a key (radio playing) before the random slideshow starts; 0 = never (default). */
    var idleSlideshowMinutes by mutableIntStateOf(sp.getInt("idle_slideshow_minutes", 0))
        private set
    var shuffle by mutableStateOf(sp.getBoolean("shuffle", false))
        private set
    var slideshowRecursive by mutableStateOf(sp.getBoolean("slideshow_recursive", true))
        private set
    var newestFirst by mutableStateOf(sp.getBoolean("newest_first", true))
        private set
    var showClock by mutableStateOf(sp.getBoolean("show_clock", true))
        private set
    /** Zoom of the number keys 1–9 in the viewer, in percent of the fitted image. */
    var digitZoomPercent by mutableIntStateOf(sp.getInt("digit_zoom", 150))
        private set
    var showRadioInfo by mutableStateOf(sp.getBoolean("show_radio_info", true))
        private set
    /** Slideshow: whole image first, then zoom in to fill the screen and pan (screensaver's `zoomScrollFill`). */
    var zoomPan by mutableStateOf(sp.getBoolean("zoom_pan", true))
        private set

    /** Media hidden with the yellow key ([Media.key]s), left out everywhere on this TV. */
    var hidden by mutableStateOf(sp.getStringSet("hidden", null).orEmpty().toSet())
        private set

    fun hide(key: String) {
        hidden = hidden + key
        sp.edit().putStringSet("hidden", hidden).apply()
    }

    /** Shows the hidden media matching [filter] again; returns how many. */
    fun unhide(filter: (String) -> Boolean): Int {
        val back = hidden.filter(filter)
        hidden = hidden - back.toSet()
        sp.edit().putStringSet("hidden", hidden).apply()
        return back.size
    }

    /** Config values for settings never touched on the TV (an explicit choice on the TV wins). */
    fun applyDefaults(defaults: SettingDefaults) {
        if (!sp.contains("slideshow_seconds")) defaults.slideshowSeconds?.let { slideshowSeconds = it }
        if (!sp.contains("shuffle")) defaults.shuffle?.let { shuffle = it }
        if (!sp.contains("slideshow_recursive")) defaults.recursive?.let { slideshowRecursive = it }
        if (!sp.contains("zoom_pan")) defaults.zoomPan?.let { zoomPan = it }
    }

    fun toggleZoomPan() {
        zoomPan = !zoomPan
        sp.edit().putBoolean("zoom_pan", zoomPan).apply()
    }

    fun cycleTheme() {
        theme = ThemeMode.entries[(theme.ordinal + 1) % ThemeMode.entries.size]
        sp.edit().putInt("theme", theme.ordinal).apply()
    }

    fun cycleColumns() {
        columns = if (columns >= 8) 3 else columns + 1
        sp.edit().putInt("columns", columns).apply()
    }

    fun cycleSlideshowSeconds() {
        val options = listOf(3, 5, 8, 10, 15, 20, 30, 45, 60)
        slideshowSeconds = options.firstOrNull { it > slideshowSeconds } ?: options.first()
        sp.edit().putInt("slideshow_seconds", slideshowSeconds).apply()
    }

    fun cycleIdleSlideshowMinutes() {
        val options = listOf(0, 1, 2, 5, 10, 15, 30)
        idleSlideshowMinutes = options.firstOrNull { it > idleSlideshowMinutes } ?: options.first()
        sp.edit().putInt("idle_slideshow_minutes", idleSlideshowMinutes).apply()
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        sp.edit().putBoolean("shuffle", shuffle).apply()
    }

    fun toggleSlideshowRecursive() {
        slideshowRecursive = !slideshowRecursive
        sp.edit().putBoolean("slideshow_recursive", slideshowRecursive).apply()
    }

    fun toggleNewestFirst() {
        newestFirst = !newestFirst
        sp.edit().putBoolean("newest_first", newestFirst).apply()
    }

    fun cycleDigitZoom() {
        val options = listOf(125, 150, 175, 200, 250, 300)
        digitZoomPercent = options.firstOrNull { it > digitZoomPercent } ?: options.first()
        sp.edit().putInt("digit_zoom", digitZoomPercent).apply()
    }

    fun toggleShowRadioInfo() {
        showRadioInfo = !showRadioInfo
        sp.edit().putBoolean("show_radio_info", showRadioInfo).apply()
    }

    fun toggleShowClock() {
        showClock = !showClock
        sp.edit().putBoolean("show_clock", showClock).apply()
    }
}
