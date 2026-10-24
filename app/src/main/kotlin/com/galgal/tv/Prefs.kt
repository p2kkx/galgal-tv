package com.galgal.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ThemeMode(val label: String) { Dark("Dunkel"), Light("Hell"), System("System") }

/**
 * On-TV settings (theme, slideshow, grid), adjustable with the remote. Server access and folders
 * come from the config file instead, see [AppConfig].
 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("galgal_tv", Context.MODE_PRIVATE)

    var theme by mutableStateOf(ThemeMode.entries.getOrElse(sp.getInt("theme", 0)) { ThemeMode.Dark })
        private set
    var columns by mutableIntStateOf(sp.getInt("columns", 5))
        private set
    var slideshowSeconds by mutableIntStateOf(sp.getInt("slideshow_seconds", 8))
        private set
    var shuffle by mutableStateOf(sp.getBoolean("shuffle", false))
        private set
    var slideshowRecursive by mutableStateOf(sp.getBoolean("slideshow_recursive", true))
        private set
    var newestFirst by mutableStateOf(sp.getBoolean("newest_first", true))
        private set
    var showClock by mutableStateOf(sp.getBoolean("show_clock", true))
        private set

    fun cycleTheme() {
        theme = ThemeMode.entries[(theme.ordinal + 1) % ThemeMode.entries.size]
        sp.edit().putInt("theme", theme.ordinal).apply()
    }

    fun cycleColumns() {
        columns = if (columns >= 8) 3 else columns + 1
        sp.edit().putInt("columns", columns).apply()
    }

    fun cycleSlideshowSeconds() {
        val options = listOf(3, 5, 8, 15, 30, 60)
        slideshowSeconds = options[(options.indexOf(slideshowSeconds) + 1) % options.size]
        sp.edit().putInt("slideshow_seconds", slideshowSeconds).apply()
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

    fun toggleShowClock() {
        showClock = !showClock
        sp.edit().putBoolean("show_clock", showClock).apply()
    }
}
