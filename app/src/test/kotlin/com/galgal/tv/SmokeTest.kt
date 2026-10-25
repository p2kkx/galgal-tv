package com.galgal.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test
    fun jsonRunsOnTheJvm() {
        assertEquals("x", JSONObject("""{"a":"x"}""").getString("a"))
    }
}
