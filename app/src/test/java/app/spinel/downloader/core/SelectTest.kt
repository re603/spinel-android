package app.spinel.downloader.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun fixture(name: String = "4k60"): List<Format> {
    val text = checkNotNull(SelectTest::class.java.classLoader).getResource("$name.json")!!.readText()
    return Format.listFrom(Json.parseToJsonElement(text).jsonObject["formats"])
}

internal fun v(id: String, ext: String, codec: String, note: String, fps: Double, tbr: Double, range: String) =
    Format.from(
        buildJsonObject {
            put("format_id", id); put("ext", ext); put("vcodec", codec); put("acodec", "none")
            put("height", 1080); put("fps", fps); put("tbr", tbr); put("dynamic_range", range)
            put("protocol", "https"); put("format_note", note)
        },
    )!!

internal fun a(id: String, ext: String, codec: String, tbr: Double, quality: Double) =
    Format.from(
        buildJsonObject {
            put("format_id", id); put("ext", ext); put("vcodec", "none"); put("acodec", codec)
            put("tbr", tbr); put("protocol", "https"); put("format_note", "medium"); put("quality", quality)
            put("audio_channels", 2); put("language_preference", -1)
        },
    )!!

class SelectTest {
    @Test
    fun listsResolutionsHighestFirst() {
        assertEquals(listOf(2160, 1440, 1080, 720, 480, 360, 240, 144), Select.resolutions(fixture()))
    }

    @Test
    fun bestIsAv1AtTopResolution() {
        val c = Select.choose(fixture(), null)!!
        assertEquals(Triple(2160, "401", 60), Triple(c.resolution, c.videoId, c.fps))
        assertEquals(VideoCodec.Av1, c.vcodec)
        // Stereo Opus is preferred over the 5.1 tracks; AV1 + Opus fits MP4.
        assertEquals("251", c.audioId)
        assertEquals("mp4", c.container)
        assertFalse(c.needsConversion)
    }

    @Test
    fun higherFrameRateBeatsCodecAndBitrate() {
        // 720p has 30 fps (136, 247) and 60 fps (298, 302, 398) streams.
        val c = Select.choose(fixture(), 720)!!
        assertEquals("398" to 60, c.videoId to c.fps)
    }

    @Test
    fun codecBeatsBitrate() {
        // At 1080p60 H.264 has the highest bitrate, AV1 the lowest.
        assertEquals("399", Select.choose(fixture(), 1080)!!.videoId)
    }

    @Test
    fun missingResolutionFallsBackToHighest() {
        assertEquals(2160, Select.choose(fixture(), 4320)!!.resolution)
    }

    @Test
    fun editorModeTakesNativeH264AndAac() {
        val c = Select.choose(fixture(), 1080, SelectOptions(editor = true))!!
        assertEquals("299" to 60, c.videoId to c.fps)
        assertEquals(AudioCodec.Aac, c.acodec)
        assertEquals("mp4", c.container)
        assertFalse(c.needsConversion)
    }

    @Test
    fun editorModeAbove1080pNeedsConversion() {
        val c = Select.choose(fixture(), 2160, SelectOptions(editor = true))!!
        assertEquals("401", c.videoId)
        assertTrue(c.needsConversion)
    }

    @Test
    fun ignoresDrcAndUnknownAudio() {
        val f = fixture()
        for (res in Select.resolutions(f)) {
            val id = Select.choose(f, res)!!.audioId!!
            assertTrue(id, !id.endsWith("-drc") && id != "773")
        }
    }

    @Test
    fun audioOnlyTakesBestOrAac() {
        val f = listOf(
            a("251", "webm", "opus", 130.0, 3.0),
            a("140", "m4a", "mp4a.40.2", 129.0, 3.0),
            a("251-drc", "webm", "opus", 130.0, 3.0),
        )
        assertEquals("251", Select.chooseAudio(f, false)!!.audioId)
        assertEquals("140", Select.chooseAudio(f, true)!!.audioId)
        // No AAC at all: fall back to the best stream.
        assertEquals(AudioCodec.Opus, Select.chooseAudio(f.take(1), true)!!.acodec)
    }

    @Test
    fun hdrIsOptIn() {
        val f = listOf(
            v("299", "mp4", "avc1.64002A", "1080p60", 60.0, 3500.0, "SDR"),
            v("399", "mp4", "av01.0.09M.08", "1080p60", 60.0, 1500.0, "SDR"),
            v("698", "mp4", "av01.0.09M.10", "1080p60 HDR", 60.0, 2000.0, "HDR10"),
            a("251", "webm", "opus", 130.0, 3.0),
            a("140", "m4a", "mp4a.40.2", 129.0, 3.0),
        )
        val sdr = Select.choose(f, null)!!
        assertEquals("399" to false, sdr.videoId to sdr.hdr)
        val hdr = Select.choose(f, null, SelectOptions(hdr = true))!!
        assertEquals("698" to true, hdr.videoId to hdr.hdr)
    }

    @Test
    fun vp9WithAacOnlyGoesToMkv() {
        val f = listOf(
            v("248", "webm", "vp9", "1080p", 30.0, 1800.0, "SDR"),
            a("140", "m4a", "mp4a.40.2", 129.0, 3.0),
        )
        assertEquals("mkv", Select.choose(f, null)!!.container)
    }

    @Test
    fun opusWinsAtEqualTierAndAv1WithOpusStaysMp4() {
        val f = listOf(
            v("399", "mp4", "av01.0.09M.08", "1080p", 30.0, 1500.0, "SDR"),
            v("248", "webm", "vp9", "1080p", 30.0, 1800.0, "SDR"),
            a("251", "webm", "opus", 130.0, 3.0),
            a("140", "m4a", "mp4a.40.2", 129.0, 3.0),
            a("251-drc", "webm", "opus", 130.0, 3.0),
        )
        val c = Select.choose(f, null)!!
        assertEquals("399" to "251", c.videoId to c.audioId)
        assertEquals("mp4", c.container)
    }

    @Test
    fun premiumEnhancedBitrateIsPreferred() {
        val f = listOf(
            v("399", "mp4", "av01.0.09M.08", "1080p", 30.0, 1500.0, "SDR"),
            v("616", "webm", "vp9", "1080p Premium", 30.0, 5000.0, "SDR"),
            a("251", "webm", "opus", 130.0, 3.0),
        )
        val c = Select.choose(f, null)!!
        assertEquals("616" to "webm", c.videoId to c.container)
    }

    @Test
    fun oddFieldsDoNotBreakAFormat() {
        val o = Json.parseToJsonElement(
            """{"format_id":"x","height":"tall","fps":null,"has_drm":"maybe","protocol":"https","vcodec":"vp9","acodec":"none"}""",
        ) as JsonObject
        val f = Format.from(o)!!
        assertNull(f.height)
        assertFalse(f.usable)
    }
}
