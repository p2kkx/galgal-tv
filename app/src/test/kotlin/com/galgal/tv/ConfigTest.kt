package com.galgal.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ConfigTest {
    private val shares = """
        shares:
          - url: https://cloud.example.com/s/AbC123
            password: "geheim"
            name: Familie
    """.trimIndent()

    @Test
    fun collectionsAsPlainLink() {
        val c = ConfigLoader.parse("$shares\ncollections: https://cloud.example.com/s/ColL1/\n").collections
        assertNotNull(c)
        assertEquals("https://cloud.example.com", c!!.serverUrl)
        assertEquals("ColL1", c.token)
        assertEquals("", c.password)
    }

    @Test
    fun collectionsAsObjectWithPassword() {
        val c = ConfigLoader.parse("$shares\ncollections:\n  url: https://cloud.example.com/index.php/s/ColL2\n  password: \"pw\"\n").collections!!
        assertEquals("https://cloud.example.com", c.serverUrl)
        assertEquals("ColL2", c.token)
        assertEquals("pw", c.password)
    }

    @Test
    fun noCollectionsKeyGivesNullAndChangesNothingElse() {
        val config = ConfigLoader.parse(shares)
        assertNull(config.collections)
        assertEquals(1, config.shares.size)
        assertEquals("Familie", config.roots.single().name)
    }

    @Test
    fun theCollectionsShareIsNotOneOfTheGalleries() {
        val config = ConfigLoader.parse("$shares\ncollections: https://cloud.example.com/s/ColL1\n")
        assertEquals(1, config.shares.size)
        assertEquals(1, config.roots.size)
        assertTrue(config.shares.none { it.token == "ColL1" })
    }

    @Test
    fun invalidCollectionsLinkDoesNotBreakTheGalleries() {
        // a typo in the album setting must not blank the whole TV: the galleries stay, the problem is shown in the settings
        val config = ConfigLoader.parse("$shares\ncollections: nonsense\n")
        assertNull(config.collections)
        assertEquals("collections: 'nonsense' ist kein Freigabelink (erwartet https://…/s/<token>)", config.collectionsProblem)
        assertEquals(1, config.shares.size)
        assertEquals(1, config.roots.size)
    }

    @Test
    fun collectionsObjectWithoutUrlIsReportedAsAProblemOnly() {
        val config = ConfigLoader.parse("$shares\ncollections:\n  password: x\n")
        assertNull(config.collections)
        assertEquals("collections: 'url' fehlt", config.collectionsProblem)
        assertEquals(1, config.shares.size)
    }

    @Test
    fun aValidCollectionsLinkHasNoProblem() {
        assertNull(ConfigLoader.parse("$shares\ncollections: https://cloud.example.com/s/ColL1\n").collectionsProblem)
        assertNull(ConfigLoader.parse(shares).collectionsProblem)
    }

    @Test
    fun blankCollectionsMeansNone() {
        assertNull(ConfigLoader.parse("$shares\ncollections: \"\"\n").collections)
    }

    @Test
    fun sharesAreStillRequiredAndUnknownKeysStayIgnored() {
        try {
            ConfigLoader.parse("collections: https://cloud.example.com/s/ColL1\n")
            fail("expected an error")
        } catch (e: IllegalArgumentException) {
            assertEquals("'shares' fehlt oder ist leer", e.message)
        }
        assertEquals(1, ConfigLoader.parse("$shares\nsomethingNew: 1\nbravia: {a: b}\n").shares.size)
    }
}
