package com.galgal.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChooseAlbumsTest {
    private fun album(id: String, name: String, modified: String, entries: Int = 1) =
        AlbumFile(id, name, deleted = false, modifiedAt = modified, entries = List(entries) { AlbumEntry("../Fotos/a$it.jpg", "a$it.jpg", 1) })

    private fun grave(id: String, at: String) = AlbumFile(id, "", deleted = true, modifiedAt = at, entries = emptyList())

    @Test
    fun theNewestFileOfAnIdWins() {
        val chosen = chooseAlbums(listOf(album("x", "Alt", "2026-10-02T00:00:00.000Z"), album("x", "Neu", "2026-10-09T00:00:00.000Z")))
        assertEquals(listOf("Neu"), chosen.map { it.name })
    }

    @Test
    fun aNewerGraveRemovesTheAlbumAndAnOlderGraveDoesNot() {
        assertTrue(chooseAlbums(listOf(album("x", "A", "2026-10-02T00:00:00.000Z"), grave("x", "2026-10-09T00:00:00.000Z"))).isEmpty())
        assertEquals(listOf("A"), chooseAlbums(listOf(album("x", "A", "2026-10-09T00:00:00.000Z"), grave("x", "2026-10-02T00:00:00.000Z"))).map { it.name })
    }

    @Test
    fun aLoneGraveIsNotListed() {
        assertTrue(chooseAlbums(listOf(grave("x", "2026-10-09T00:00:00.000Z"))).isEmpty())
    }

    @Test
    fun sortsByNameIgnoringCase() {
        val names = chooseAlbums(listOf(album("1", "bravo", "2026-01-01T00:00:00Z"), album("2", "Alpha", "2026-01-01T00:00:00Z"), album("3", "charlie", "2026-01-01T00:00:00Z")))
        assertEquals(listOf("Alpha", "bravo", "charlie"), names.map { it.name })
    }

    @Test
    fun albumsWithoutAnyPictureEntryAreNotListed() {
        assertEquals(listOf("B"), chooseAlbums(listOf(album("1", "A", "2026-01-01T00:00:00Z", entries = 0), album("2", "B", "2026-01-01T00:00:00Z"))).map { it.name })
    }

    @Test
    fun timestampsWithAndWithoutMillisAreComparedAsTimes() {
        // as text "…00Z" > "…00.500Z" would be wrong: 'Z' sorts after '.'
        val chosen = chooseAlbums(listOf(album("x", "Alt", "2026-10-02T10:00:00Z"), album("x", "Neu", "2026-10-02T10:00:00.500Z")))
        assertEquals(listOf("Neu"), chosen.map { it.name })
    }

    @Test
    fun unparsableTimestampsLoseAgainstRealOnes() {
        val chosen = chooseAlbums(listOf(album("x", "Kaputt", "garbage"), album("x", "Gut", "2026-10-02T10:00:00Z")))
        assertEquals(listOf("Gut"), chosen.map { it.name })
    }
}
