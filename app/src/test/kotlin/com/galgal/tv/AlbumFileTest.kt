package com.galgal.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumFileTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/albums/$name")!!.readBytes().toString(Charsets.UTF_8)

    @Test
    fun readsFileWrittenByGalgalLinux() {
        val album = parseAlbumFile(resource("linux-generated.galgal.json"))!!
        assertEquals("6f1c2b7e-1111-2222-3333-444455556666", album.id)
        assertEquals("Urlaub 2026 🏖️ Ärger", album.name)
        assertFalse(album.deleted)
        assertEquals("2026-10-24T12:30:00.250Z", album.modifiedAt)
        // the local-only entry (path null, localOnly set) is gone; only pictures with a path remain
        assertEquals(listOf("../Fotos/2026/IMG_0001.jpg", "../Weg/ohne Treffer.jpg"), album.entries.map { it.path })
        assertEquals(listOf("IMG_0001.jpg", "ohne Treffer.jpg"), album.entries.map { it.name })
        assertEquals(3481234L, album.entries[0].size)
    }

    @Test
    fun readsFileWrittenByThePhone() {
        val album = parseAlbumFile(resource("phone-written.galgal.json"))!!
        assertEquals("6f1c2b7e-aaaa-bbbb-cccc-111122223333", album.id)
        assertEquals("2025-10-09T09:00:00.000Z", album.modifiedAt)
        // the phone's own local-only entry and the one of the PC are not for the TV
        assertEquals(listOf("../Fotos/2026/IMG_0001.jpg"), album.entries.map { it.path })
    }

    @Test
    fun graveIsMarkedDeleted() {
        val grave = parseAlbumFile(resource("linux-generated-grave.galgal.json"))!!
        assertTrue(grave.deleted)
        assertEquals("abc", grave.id)
        assertTrue(grave.entries.isEmpty())
    }

    @Test
    fun rejectsForeignFutureAndBrokenFiles() {
        for (bad in listOf(
            """{"format":"something-else","version":1,"id":"x"}""",
            """{"format":"galgal-collection","version":2,"id":"x","name":"n","items":[]}""",
            """{"format":"galgal-collection","version":1,"name":"n","items":[]}""",
            """{"format":"galgal-collection","version":1,"id":"","name":"n"}""",
            "not json at all",
            "",
            "[]",
        )) {
            assertNull(bad, parseAlbumFile(bad))
        }
    }

    @Test
    fun ignoresUnknownFields() {
        val album = parseAlbumFile(
            """{"format":"galgal-collection","version":1,"id":"x","name":"n","extra":{"a":1},
               "items":[{"path":"../a.jpg","name":"a.jpg","size":1,"addedAt":"2026-01-01T00:00:00Z","future":true}],"removed":[]}""",
        )
        assertNotNull(album)
        assertEquals(1, album!!.entries.size)
    }

    @Test
    fun itemWithoutAnyPathIsSkipped() {
        val album = parseAlbumFile(
            """{"format":"galgal-collection","version":1,"id":"x","name":"n",
               "items":[{"name":"a.jpg","size":1},{"path":null,"name":"b.jpg","size":2},{"path":"","name":"c.jpg","size":3},{"path":"../d.jpg","name":"d.jpg","size":4}]}""",
        )!!
        assertEquals(listOf("d.jpg"), album.entries.map { it.name })
    }

    @Test
    fun missingNameAndItemsGiveAnEmptyAlbumNotACrash() {
        val album = parseAlbumFile("""{"format":"galgal-collection","version":1,"id":"x"}""")!!
        assertEquals("", album.name)
        assertTrue(album.entries.isEmpty())
    }
}
