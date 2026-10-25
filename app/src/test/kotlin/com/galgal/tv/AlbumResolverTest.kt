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

        suspend fun list(share: String, folder: String): List<WebDavEntry>? {
            val key = "$share|$folder"
            calls += key
            if (key in failFor) throw IllegalStateException("HTTP 500")
            return content[key]?.map { WebDavEntry(it, it.substringAfterLast('/'), false, 10, "image/jpeg", 0L) }
        }
    }

    private fun entry(path: String) = AlbumEntry(path, path.substringAfterLast('/'), 10)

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
    fun theFirstConfirmedCandidateWins() {
        val tree = Tree(Triple("share:A", "Backup/Familie", listOf("Backup/Familie/x.jpg")), Triple("share:A", "", listOf("x.jpg")))
        assertEquals("Backup/Familie/x.jpg", resolve(tree, "../Familie/Backup/Familie/x.jpg").single().entry.path)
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
