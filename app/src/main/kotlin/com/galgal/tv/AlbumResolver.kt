package com.galgal.tv

import kotlinx.coroutines.CancellationException

/** A configured share and the folder name Nextcloud reports for it (`displayname` of its root). */
data class ShareName(val shareId: String, val folderName: String)

/** An album entry found on a share; [entry] is what the folder listing returned (path relative to the share). */
data class ResolvedEntry(val shareId: String, val entry: WebDavEntry)

private fun normalised(path: String): List<String> {
    val out = ArrayList<String>()
    for (segment in path.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (out.isNotEmpty()) out.removeAt(out.lastIndex) // leading ones have nothing to remove: they only say "up from the album folder"
            else -> out += segment
        }
    }
    return out
}

/**
 * Where an album entry could be on a share. The TV only knows share links, not the user's folder tree, so the entry path (relative to
 * the album file, e.g. `../Fotos/Familie/2026/a.jpg`) is searched for the share's folder name: what follows it is the path inside the
 * share. A name that occurs several times gives several candidates, left to right; paths that name no share give none.
 */
fun candidatePaths(entryPath: String, shares: List<ShareName>): List<Pair<String, String>> {
    val segments = normalised(entryPath)
    val out = mutableListOf<Pair<String, String>>()
    for (i in segments.indices) {
        for (share in shares) {
            if (share.folderName.isNotEmpty() && segments[i] == share.folderName && i + 1 < segments.size) {
                out += share.shareId to segments.drop(i + 1).joinToString("/")
            }
        }
    }
    return out
}

/**
 * Can this file be the picture the album recorded? Sizes drift legitimately (the phone and the PC write tags into the files), so equal
 * or "grown by about a metadata packet" is fine: within 2 % of the album's size, but at least 8 KiB and at most 256 KiB. An unknown
 * size (0) on either side says nothing. A different photo with the same name is usually far off.
 */
internal fun sizeCompatible(albumSize: Long, fileSize: Long): Boolean {
    if (albumSize <= 0 || fileSize <= 0) return true
    val tolerance = minOf(maxOf(8 * 1024L, albumSize / 50), 256 * 1024L)
    return kotlin.math.abs(albumSize - fileSize) <= tolerance
}

/**
 * Finds the entries on the shares: a candidate counts only if the listing of its folder (each folder is listed at most once, a
 * failing listing counts as "not there") contains that file and its size fits ([sizeCompatible]). If several candidates are confirmed
 * the one with exactly the recorded size wins; if they still cannot be told apart the entry is dropped – a wrong picture is worse than
 * a missing one. Entries that cannot be confirmed are left out silently, and a picture named twice appears once. The order of
 * [entries] is kept.
 */
suspend fun resolveAlbum(
    entries: List<AlbumEntry>,
    shares: List<ShareName>,
    list: suspend (shareId: String, folder: String) -> List<WebDavEntry>?,
): List<ResolvedEntry> {
    val listings = HashMap<String, List<WebDavEntry>?>()
    val seen = HashSet<String>()
    val out = mutableListOf<ResolvedEntry>()
    for (album in entries) {
        val confirmed = mutableListOf<ResolvedEntry>()
        for ((shareId, path) in candidatePaths(album.path, shares)) {
            val folder = path.substringBeforeLast('/', "")
            val key = "$shareId|$folder"
            if (key !in listings) {
                listings[key] = try {
                    list(shareId, folder)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
            listings[key]?.firstOrNull { it.path == path && !it.isDirectory && sizeCompatible(album.size, it.size) }
                ?.let { confirmed += ResolvedEntry(shareId, it) }
        }
        val chosen = when {
            confirmed.size <= 1 -> confirmed.firstOrNull()
            else -> confirmed.filter { album.size > 0 && it.entry.size == album.size }.singleOrNull()
        } ?: continue
        if (seen.add("${chosen.shareId}|${chosen.entry.path}")) out += chosen
    }
    return out
}
