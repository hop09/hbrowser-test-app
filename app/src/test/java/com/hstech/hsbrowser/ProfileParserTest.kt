package com.hstech.hsbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ProfileParserTest {
    @Test
    fun parsesOsBrowserAndIsoTimestamp() {
        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
        assertEquals("Windows 10", ProfileParser.parseOS(ua))
        assertEquals("Chrome 142", ProfileParser.parseBrowser(ua))
        assertNotNull(ProfileParser.parseIsoUtc("2026-12-08T12:30:00Z"))
    }
}
