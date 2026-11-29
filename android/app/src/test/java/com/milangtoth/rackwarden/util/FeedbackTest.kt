package com.milangtoth.rackwarden.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class FeedbackTest {
    private val details = Feedback.details("2.1.0", 41, "Android 16 (API 36)", "Google Pixel 9")

    private fun query(url: String): Map<String, String> = URI(url).rawQuery.split("&").associate {
        val (key, value) = it.split("=", limit = 2)
        key to URLDecoder.decode(value, "UTF-8")
    }

    @Test
    fun `details list the app, system and device`() {
        assertEquals("Rackwarden 2.1.0 (41)\nAndroid 16 (API 36)\nGoogle Pixel 9", details)
    }

    @Test
    fun `links open the right form with the details`() {
        for (kind in Feedback.Kind.entries) {
            val url = Feedback.url(kind, details)
            assertTrue(url.startsWith("https://github.com/milangtoth/rackwarden/issues/new?"))
            assertEquals(mapOf("template" to kind.template, "details" to details), query(url))
        }
    }

    @Test
    fun `spaces and plus signs survive`() {
        val url = Feedback.url(Feedback.Kind.PROBLEM, "a+b & c")
        assertTrue(url, url.endsWith("details=a%2Bb%20%26%20c"))
    }
}
