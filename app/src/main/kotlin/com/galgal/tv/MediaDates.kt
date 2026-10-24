package com.galgal.tv

import java.time.LocalDate
import java.time.ZoneId

/**
 * "Smart" sort date, same as galgal's phone app (`core-database/MediaDates`): EXIF date first,
 * then a date in the file name, then the file's own date.
 */
object MediaDates {
    // yyyyMMdd with or without separators, optionally followed by HHmm[ss] (again with or
    // without separators) – e.g. IMG_20231005_123456, 2023-10-05 12.34.56, IMG-20231005-WA0001.
    private val FILE_NAME_DATE = Regex(
        """(?<!\d)((?:19|20)\d{2})([-_.]?)(\d{2})\2(\d{2})(?:[-_ T.]?(\d{2})[-_.:]?(\d{2})(?:[-_.:]?(\d{2}))?)?""",
    )

    /** Epoch millis of the first plausible date in [fileName] (local time zone), `null` if there is none. */
    fun fromFileName(fileName: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        for (match in FILE_NAME_DATE.findAll(fileName)) {
            val g = match.groupValues
            val date = runCatching { LocalDate.of(g[1].toInt(), g[3].toInt(), g[4].toInt()) }.getOrNull() ?: continue
            if (date.isAfter(LocalDate.now(zone).plusDays(1))) continue
            val time = if (g[5].isNotEmpty()) {
                runCatching { date.atTime(g[5].toInt(), g[6].toInt(), g[7].ifEmpty { "0" }.toInt()) }.getOrNull()
            } else {
                null
            }
            return (time ?: date.atStartOfDay()).atZone(zone).toInstant().toEpochMilli()
        }
        return null
    }

    fun smart(exifTakenAt: Long?, fileName: String, fileDate: Long): Long =
        exifTakenAt ?: fromFileName(fileName) ?: fileDate
}
