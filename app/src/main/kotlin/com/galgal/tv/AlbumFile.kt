package com.galgal.tv

import org.json.JSONException
import org.json.JSONObject

/**
 * A picture of an album as the album file names it: [path] is relative to the folder of the album file (`../Fotos/2026/a.jpg`),
 * [name] and [size] are the file's. Entries that exist only on one device (`localOnly`) are not here: the TV cannot show them.
 */
data class AlbumEntry(val path: String, val name: String, val size: Long)

/** One `*.galgal.json` (format 4.2 of the galgal apps). A [deleted] album is a grave marker and has no entries. */
data class AlbumFile(val id: String, val name: String, val deleted: Boolean, val modifiedAt: String, val entries: List<AlbumEntry>)

private const val FORMAT = "galgal-collection"
private const val MAX_VERSION = 1

/** `null` for anything that is not a readable album file of a version this app knows (other format, newer version, no id, broken JSON). */
fun parseAlbumFile(json: String): AlbumFile? {
    val o = try {
        JSONObject(json)
    } catch (e: JSONException) {
        return null
    }
    if (o.optString("format") != FORMAT || o.optInt("version", 0) > MAX_VERSION) return null
    val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return null
    if (o.optBoolean("deleted", false)) return AlbumFile(id, "", deleted = true, modifiedAt = o.optString("deletedAt"), entries = emptyList())
    val items = o.optJSONArray("items")
    val entries = buildList {
        for (i in 0 until (items?.length() ?: 0)) {
            val item = items?.optJSONObject(i) ?: continue
            if (item.isNull("path")) continue // local-only on some device: not for the TV
            val path = item.optString("path").takeIf { it.isNotEmpty() } ?: continue
            add(AlbumEntry(path, item.optString("name").ifEmpty { path.substringAfterLast('/') }, item.optLong("size", 0)))
        }
    }
    return AlbumFile(id, o.optString("name"), deleted = false, modifiedAt = o.optString("modifiedAt"), entries = entries)
}

private fun albumTime(iso: String): Long = try {
    java.time.Instant.parse(iso).toEpochMilli()
} catch (e: java.time.format.DateTimeParseException) {
    0L
}

/**
 * The albums to list from all files found in the folder: of several files with one id the newest one counts (a grave marker carries
 * its deletion time in [AlbumFile.modifiedAt]), graves and albums without any picture entry are not listed, sorted by name.
 */
fun chooseAlbums(files: List<AlbumFile>): List<AlbumFile> =
    files.groupBy { it.id }.values
        .map { group -> group.maxByOrNull { albumTime(it.modifiedAt) }!! }
        .filter { !it.deleted && it.entries.isNotEmpty() }
        .sortedBy { it.name.lowercase() }
