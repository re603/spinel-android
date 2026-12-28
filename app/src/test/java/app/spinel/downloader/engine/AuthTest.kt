package app.spinel.downloader.engine

import app.spinel.downloader.core.safeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthTest {
    @Test
    fun cookiesBecomeACookieFile() {
        val text = Auth.toNetscape(listOf("SAPISID" to "abc", "PREF" to "f6=1&tz=UTC", "SAPISID" to "again"), nowSeconds = 1_000)
        val lines = text.trim().lines()
        assertEquals("# Netscape HTTP Cookie File", lines[0])
        // One line per cookie name, the first value wins.
        assertEquals(3, lines.size)
        assertEquals(".youtube.com\tTRUE\t/\tTRUE\t${1_000 + 2L * 365 * 24 * 3600}\tSAPISID\tabc", lines[1])
        assertTrue(lines[2].endsWith("\tPREF\tf6=1&tz=UTC"))
    }

    @Test
    fun answersThatAreNotAnAccountListGiveNothing() {
        assertNull(Auth.parseAccount(""))
        assertNull(Auth.parseAccount(")]}'\n{\"data\":{}}"))
        assertNull(Auth.parseAccount("<html>Sign in</html>"))
    }
}

class NamesTest {
    @Test
    fun longNamesInAnyScriptFitTheFileSystem() {
        // Android allows 255 bytes; the index, the quality and the extension need room too.
        val name = safeName("字".repeat(200))
        assertTrue(name.toByteArray(Charsets.UTF_8).size <= 180)
        assertTrue(name.isNotEmpty())
        val emoji = safeName("😀".repeat(100))
        assertTrue(emoji.toByteArray(Charsets.UTF_8).size <= 180)
        assertTrue(!emoji.last().isHighSurrogate())
    }
}
