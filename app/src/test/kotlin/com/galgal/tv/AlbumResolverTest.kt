package com.galgal.tv

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumResolverTest {
    private val familie = ShareName("share:A", "Familie")
    private val urlaub = ShareName("share:B", "Urlaub")
    private val shares = listOf(familie, urlaub)

    private fun file(path: String) = WebDavEntry(path, path.substringAfterLast('/'), false, 10, "image/jpeg", 0L)

    /** Server side as seen through a share: (share id, folder) → file paths (relative to the share) in that folder. */
    private class Tree(vararg folders: Triple<String, String, List<String>>) {
        val content = folders.associate { (share, folder, files) -> "$share|$folder" to files }
        val calls = mutableListOf<String>()
        var failFor: Set<String> = emptySet()
        /** Size of a file by its path in the share; 10 unless set. */
        val sizes = mutableMapOf<String, Long>()

        suspend fun list(share: String, folder: String): List<WebDavEntry>? {
            val key = "$share|$folder"
            calls += key
            if (key in failFor) throw IllegalStateException("HTTP 500")
            return content[key]?.map { WebDavEntry(it, it.substringAfterLast('/'), false, sizes[it] ?: 10, "image/jpeg", 0L) }
        }
    }

    private fun entry(path: String, size: Long = 10) = AlbumEntry(path, path.substringAfterLast('/'), size)

    private fun resolve(tree: Tree, vararg paths: String) =
        runBlocking { resolveAlbum(paths.map(::entry), shares, tree::list) }

    @Test
    fun candidatesFollowTheShareFolderNameAfterTheLeadingParents() {
        assertEquals(listOf("share:A" to "2026/a.jpg"), candidatePaths("../Fotos/Familie/2026/a.jpg", shares))
        assertEquals(listOf("share:A" to "2026/a.jpg"), candidatePaths("../../Fotos/Familie/2026/a.jpg", shares))
        assertEquals(listOf("share:A" to "a.jpg"), candidatePaths("../Familie/a.jpg", shares))
        assertEquals(listOf("share:A" to "Backup/Familie/x.jpg", "share:A" to "x.jpg"), candidatePaths("../Familie/Backup/Familie/x.jpg", shares))
        assertEquals(listOf("share:A" to "a.jpg"), candidatePaths("../Fotos/x/../Familie/a.jpg", shares)) // inner ".." is resolved
        assertTrue(candidatePaths("2026/a.jpg", shares).isEmpty()) // nothing names a share
        assertTrue(candidatePaths("../Fotos/Familie", shares).isEmpty()) // the share folder itself is not a picture
    }

    @Test
    fun defaultLayoutIsResolved() {
        val r = resolve(Tree(Triple("share:A", "2026", listOf("2026/a.jpg"))), "../Fotos/Familie/2026/a.jpg")
        assertEquals(listOf("share:A"), r.map { it.shareId })
        assertEquals("2026/a.jpg", r.single().entry.path)
    }

    @Test
    fun pathWithoutAShareNameIsDroppedWithoutAnyRequest() {
        val tree = Tree()
        assertTrue(resolve(tree, "2026/a.jpg", "../Fotos/Sonstiges/b.jpg").isEmpty())
        assertTrue(tree.calls.isEmpty())
    }

    @Test
    fun nameAppearingTwiceTakesTheCandidateThatExists() {
        val tree = Tree(Triple("share:A", "", listOf("x.jpg")))
        val r = resolve(tree, "../Familie/Backup/Familie/x.jpg")
        assertEquals("x.jpg", r.single().entry.path)
        assertEquals(listOf("share:A|Backup/Familie", "share:A|"), tree.calls) // the first one was tried and rejected
    }

    @Test
    fun twoConfirmedCandidatesThatCannotBeToldApartAreDroppedNotGuessed() {
        val tree = Tree(Triple("share:A", "Backup/Familie", listOf("Backup/Familie/x.jpg")), Triple("share:A", "", listOf("x.jpg")))
        assertTrue(resolve(tree, "../Familie/Backup/Familie/x.jpg").isEmpty())
    }

    @Test
    fun theSizeTellsTwoConfirmedCandidatesApart() {
        val tree = Tree(Triple("share:A", "Backup/Familie", listOf("Backup/Familie/x.jpg")), Triple("share:A", "", listOf("x.jpg")))
        tree.sizes["Backup/Familie/x.jpg"] = 5_000_000
        tree.sizes["x.jpg"] = 3_000_000
        val r = runBlocking { resolveAlbum(listOf(entry("../Familie/Backup/Familie/x.jpg", 3_000_000)), shares, tree::list) }
        assertEquals("x.jpg", r.single().entry.path)
    }

    @Test
    fun sameNameInTwoSharesIsToldApartBySize() {
        val sameName = listOf(ShareName("share:A", "Fotos"), ShareName("share:B", "Fotos"))
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg")), Triple("share:B", "2026", listOf("2026/a.jpg")))
        tree.sizes["2026/a.jpg"] = 1_000_000 // both have the file; only the sizes of the two shares differ → use a per-share map
        val bySize = object {
            suspend fun list(share: String, folder: String): List<WebDavEntry>? =
                tree.list(share, folder)?.map { it.copy(size = if (share == "share:B") 2_000_000 else 1_000_000) }
        }
        val r = runBlocking { resolveAlbum(listOf(entry("../Fotos/2026/a.jpg", 2_000_000)), sameName, bySize::list) }
        assertEquals("share:B", r.single().shareId)
        assertTrue(runBlocking { resolveAlbum(listOf(entry("../Fotos/2026/a.jpg", 1_500_000)), sameName, bySize::list) }.isEmpty()) // no size fits either
    }

    @Test
    fun aDifferentPictureWithTheSamePathIsRejectedBySize() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/IMG_0001.jpg")))
        tree.sizes["2026/IMG_0001.jpg"] = 4_000_000 // another photo that happens to have the same name
        assertTrue(runBlocking { resolveAlbum(listOf(entry("../Fotos/Familie/2026/IMG_0001.jpg", 2_500_000)), shares, tree::list) }.isEmpty())
    }

    @Test
    fun growthByWrittenMetadataIsAccepted() {
        // the phone or the PC wrote tags (XMP) into the file after the album recorded its size
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg")))
        tree.sizes["2026/a.jpg"] = 3_004_000
        assertEquals(1, runBlocking { resolveAlbum(listOf(entry("../Familie/2026/a.jpg", 3_000_000)), shares, tree::list) }.size)
        tree.sizes["2026/a.jpg"] = 3_000_000 + 300_000 // more than a metadata packet
        assertTrue(runBlocking { resolveAlbum(listOf(entry("../Familie/2026/a.jpg", 3_000_000)), shares, tree::list) }.isEmpty())
    }

    @Test
    fun smallFilesToleranceIsAtLeastEightKilobytes() {
        val tree = Tree(Triple("share:A", "", listOf("tiny.jpg")))
        tree.sizes["tiny.jpg"] = 60_000
        assertEquals(1, runBlocking { resolveAlbum(listOf(entry("../Familie/tiny.jpg", 53_000)), shares, tree::list) }.size) // +7000
        assertTrue(runBlocking { resolveAlbum(listOf(entry("../Familie/tiny.jpg", 40_000)), shares, tree::list) }.isEmpty())
    }

    @Test
    fun anUnknownSizeAcceptsTheFile() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg")))
        tree.sizes["2026/a.jpg"] = 3_000_000
        assertEquals(1, runBlocking { resolveAlbum(listOf(entry("../Familie/2026/a.jpg", 0)), shares, tree::list) }.size)
        tree.sizes["2026/a.jpg"] = 0
        assertEquals(1, runBlocking { resolveAlbum(listOf(entry("../Familie/2026/a.jpg", 3_000_000)), shares, tree::list) }.size)
    }

    @Test
    fun umlautsSpacesAndSpecialCharactersSurvive() {
        val rel = "Ärger & 100%/#1 ü.jpg"
        val r = resolve(Tree(Triple("share:A", "Ärger & 100%", listOf(rel))), "../Fotos/Familie/$rel")
        assertEquals(rel, r.single().entry.path)
    }

    @Test
    fun severalSharesInOneAlbum() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg")), Triple("share:B", "", listOf("b.jpg")))
        val r = resolve(tree, "../Fotos/Familie/2026/a.jpg", "../Fotos/Urlaub/b.jpg")
        assertEquals(listOf("share:A", "share:B"), r.map { it.shareId })
    }

    @Test
    fun missingFolderOrFileIsDropped() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/other.jpg")))
        assertTrue(resolve(tree, "../Fotos/Familie/2026/a.jpg", "../Fotos/Familie/2027/b.jpg").isEmpty())
    }

    @Test
    fun aFolderIsNotAPicture() {
        val listFolderWithADirectory: suspend (String, String) -> List<WebDavEntry>? =
            { _, _ -> listOf(WebDavEntry("2026", "2026", true, 0, null, 0L)) }
        assertTrue(runBlocking { resolveAlbum(listOf(entry("../Familie/2026")), shares, listFolderWithADirectory) }.isEmpty())
    }

    @Test
    fun listingFailureDropsOnlyThatCandidate() {
        val tree = Tree(Triple("share:A", "", listOf("x.jpg")))
        tree.failFor = setOf("share:A|Backup/Familie")
        assertEquals("x.jpg", resolve(tree, "../Familie/Backup/Familie/x.jpg").single().entry.path)
        // and a failing listing alone just drops the entry
        val broken = Tree()
        broken.failFor = setOf("share:A|2026")
        assertTrue(resolve(broken, "../Familie/2026/a.jpg").isEmpty())
    }

    @Test
    fun eachFolderIsListedOnce() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg", "2026/b.jpg", "2026/c.jpg")))
        val r = resolve(tree, "../Familie/2026/a.jpg", "../Familie/2026/b.jpg", "../Familie/2026/c.jpg", "../Familie/2026/missing.jpg")
        assertEquals(3, r.size)
        assertEquals(listOf("share:A|2026"), tree.calls)
    }

    @Test
    fun theSamePictureTwiceIsOnePicture() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg")))
        assertEquals(1, resolve(tree, "../Familie/2026/a.jpg", "../Fotos/Familie/2026/a.jpg").size)
    }

    @Test
    fun theOrderOfTheAlbumIsKept() {
        val tree = Tree(Triple("share:A", "2026", listOf("2026/a.jpg", "2026/b.jpg")), Triple("share:B", "", listOf("c.jpg")))
        val r = resolve(tree, "../Urlaub/c.jpg", "../Familie/2026/b.jpg", "../Familie/2026/a.jpg")
        assertEquals(listOf("c.jpg", "2026/b.jpg", "2026/a.jpg"), r.map { it.entry.path })
    }
}
