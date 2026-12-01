package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinovelibConstantsTest {
    @Test
    fun mobileDetailUrlUsesCurrentHostAndRecognizesLegacyLinks() {
        val currentUrl = LinovelibConstants.mobileDetailUrl("123")
        assertEquals("https://www.bilinovel.com/novel/123.html", currentUrl)
        assertEquals("123", LinovelibConstants.extractBookIdFromUrl(currentUrl))
        assertEquals(
            "123",
            LinovelibConstants.extractBookIdFromUrl("https://m.bilinovel.com/novel/123.html")
        )
    }

    @Test
    fun extractBookIdFromDesktopDetailUrl() {
        assertEquals(
            "123",
            LinovelibConstants.extractBookIdFromUrl("https://www.linovelib.com/novel/123.html")
        )
    }

    @Test
    fun extractBookIdFromBilinovelNetDetailUrl() {
        assertEquals(
            "123",
            LinovelibConstants.extractBookIdFromUrl("https://www.bilinovel.net/novel/123.html")
        )
    }

    @Test
    fun extractBookIdRejectsUnrelatedHost() {
        assertNull(LinovelibConstants.extractBookIdFromUrl("https://example.com/novel/4359.html"))
    }
}
