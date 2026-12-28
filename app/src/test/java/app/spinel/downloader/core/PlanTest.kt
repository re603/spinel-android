package app.spinel.downloader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTest {
    @Test
    fun normalDownloadCopiesStreams() {
        val p = Planner.video(fixture(), 1080, PlanSettings(), false)!!
        assertEquals(listOf("-f", "399+251", "--merge-output-format", "mp4"), p.args)
        assertEquals("AV1 · 60 fps · MP4" to "mp4", p.detail to p.ext)
        assertNull(p.convert)
        assertNotNull(p.total)
    }

    @Test
    fun editorModeUsesNativeH264UpTo1080p() {
        val p = Planner.video(fixture(), 1080, PlanSettings(), true)!!
        assertEquals("299+140", p.args[1])
        assertEquals("H.264 · 60 fps · MP4", p.detail)
        assertNull(p.convert)
    }

    @Test
    fun editorModeConvertsAbove1080p() {
        val p = Planner.video(fixture(), 2160, PlanSettings(), true)!!
        assertEquals("401+251", p.args[1])
        // Opus audio is converted to AAC along with the video.
        assertEquals(ConvertTarget.H264 to false, p.convert to p.copyAudio)
        assertEquals("mp4", p.ext)
    }

    @Test
    fun proresAlwaysConvertsFromTheBestStream() {
        val settings = PlanSettings(prores = true)
        val p = Planner.video(fixture(), 1080, settings, true)!!
        assertEquals("399+251", p.args[1])
        assertEquals(ConvertTarget.ProRes, p.convert)
        assertEquals("mov", p.ext)
        // ProRes is an editor-mode option only.
        assertNull(Planner.video(fixture(), 1080, settings, false)!!.convert)
    }

    @Test
    fun audioOnlyPlans() {
        val f = fixture()
        val original = Planner.audio(f, PlanSettings(), false)!!
        assertEquals(listOf("-f", "251", "-x"), original.args)
        assertEquals("opus", original.ext)
        val mp3 = Planner.audio(f, PlanSettings(audioFormat = AudioFormat.Mp3), false)!!
        assertEquals("mp3", mp3.ext)
        assertTrue("mp3" in mp3.args)
        // Editor-friendly keeps YouTube's AAC stream as M4A.
        assertEquals("m4a", Planner.audio(f, PlanSettings(audioFormat = AudioFormat.Mp3), true)!!.ext)
    }

    @Test
    fun offersListEveryResolution() {
        val offers = Offers.video(fixture(), PlanSettings(), true)
        assertEquals(listOf(2160, 1440, 1080, 720, 480, 360, 240, 144), offers.map { it.resolution })
        assertEquals(listOf(true, true, false), offers.take(3).map { it.converts })
    }
}

class TextTest {
    @Test
    fun fileNamesAreMadeSafe() {
        assertEquals("A B C D", safeName("A/B: \"C\"? <D>|*"))
        assertEquals("trailing dots", safeName("  trailing dots... "))
        assertEquals("video", safeName("???"))
    }

    @Test
    fun sizesAndClocks() {
        assertEquals("1.50 GB", formatSize(1610612736))
        assertEquals("124 MB", formatSize(130023424))
        assertEquals("3.4 MB", formatSize(3565158))
        assertEquals("", formatSize(null))
        assertEquals("3:32", formatClock(212.0))
        assertEquals("1:02:05", formatClock(3725.0))
        assertEquals("a · b", joinDots("a", "", null, "b"))
    }
}

class LinksTest {
    @Test
    fun recognisesTheUsualShapes() {
        assertEquals(Link.Video("dQw4w9WgXcQ", null), Links.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(Link.Video("dQw4w9WgXcQ", null), Links.parse("youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals(Link.Video("r5DwqiLFDi0", null), Links.parse("https://m.youtube.com/shorts/r5DwqiLFDi0"))
        assertEquals(Link.Video("dQw4w9WgXcQ", null), Links.parse("https://music.youtube.com/watch?v=dQw4w9WgXcQ&feature=share"))
        assertEquals(
            Link.Video("aqz-KE-bpKQ", "PL1GCYVHkBJ0H7IRnYnCegf4s18QqdZKfZ"),
            Links.parse("https://www.youtube.com/watch?v=aqz-KE-bpKQ&list=PL1GCYVHkBJ0H7IRnYnCegf4s18QqdZKfZ"),
        )
        assertEquals(
            Link.Playlist("PL1GCYVHkBJ0H7IRnYnCegf4s18QqdZKfZ"),
            Links.parse("https://youtube.com/playlist?list=PL1GCYVHkBJ0H7IRnYnCegf4s18QqdZKfZ"),
        )
    }

    @Test
    fun mixesAndOtherSitesAreNotPlaylists() {
        assertEquals(Link.Video("dQw4w9WgXcQ", null), Links.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ"))
        assertEquals(Link.Other, Links.parse("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(Link.Other, Links.parse("https://www.youtube.com/feed/subscriptions"))
        assertNull(Links.parse("not a link"))
        assertNull(Links.parse("hello"))
    }

    @Test
    fun findsTheLinkInsideSharedText() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=x", Links.extract("Watch this! https://youtu.be/dQw4w9WgXcQ?si=x"))
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ",
            Links.extract("See https://example.com/a and https://youtu.be/dQw4w9WgXcQ."),
        )
        assertEquals("plain words", Links.extract(" plain words "))
    }
}

class ErrorsTest {
    private fun message(stderr: String) = Errors.classify(stderr).message.orEmpty()

    @Test
    fun errorsArePutInPlainWords() {
        assertEquals(
            "This video is not available on YouTube. It may have been removed or made private.",
            message("WARNING: x\nERROR: [youtube] abcdefghijk: Video unavailable"),
        )
        assertTrue(
            message("ERROR: Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>")
                .startsWith("Could not reach YouTube."),
        )
        assertEquals("Something new happened", message("ERROR: [youtube] abcdefghijk: Something new happened"))
        assertEquals("Something else", message("ERROR: Something else"))
        assertEquals(Errors.NO_REASON, message("no error line here"))
    }

    @Test
    fun signInRequestsAreRecognised() {
        assertTrue(Errors.classify("ERROR: [youtube] abcdefghijk: Sign in to confirm you're not a bot.") is YtError.SignInRequired)
    }
}
