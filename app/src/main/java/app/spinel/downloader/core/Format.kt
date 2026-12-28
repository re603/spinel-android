package app.spinel.downloader.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class VideoCodec(val label: String) { Other(""), H264("H.264"), Vp9("VP9"), Av1("AV1") }

enum class AudioCodec { Other, Aac, Opus }

/** One stream of a video, as yt-dlp describes it. */
data class Format(
    val formatId: String,
    val ext: String = "",
    val vcodec: String? = null,
    val acodec: String? = null,
    val height: Int? = null,
    val width: Int? = null,
    val fps: Double? = null,
    val tbr: Double? = null,
    val dynamicRange: String? = null,
    val protocol: String = "",
    val formatNote: String? = null,
    val languagePreference: Int? = null,
    val audioChannels: Int? = null,
    val filesize: Long? = null,
    val filesizeApprox: Long? = null,
    val quality: Double? = null,
    /** null: not stated or false. true: protected. false with [drmUnclear]: possibly protected. */
    val drm: Boolean = false,
    val drmUnclear: Boolean = false,
) {
    /** Can be fetched directly: not protected, plain HTTP. */
    val usable get() = !drm && !drmUnclear && protocol.startsWith("http")
    val hls get() = protocol.startsWith("m3u8")
    val drc get() = formatId.endsWith("-drc") || formatNote?.contains("DRC") == true
    val isVideoOnly get() = vcodec != null && vcodec != "none" && acodec == "none"
    val isAudioOnly get() = acodec != null && acodec != "none" && vcodec == "none"
    val isHdr get() = dynamicRange != null && dynamicRange != "SDR"
    val premium get() = formatNote?.contains("Premium") == true
    val fpsRounded get() = (fps ?: 0.0).roundToInt()
    val size get() = filesize ?: filesizeApprox
    val kbps get() = (tbr ?: 0.0).roundToLong()

    val videoCodec: VideoCodec
        get() {
            val c = vcodec.orEmpty()
            return when {
                c.startsWith("av01") -> VideoCodec.Av1
                c.startsWith("vp9") || c.startsWith("vp09") -> VideoCodec.Vp9
                c.startsWith("avc1") || c.startsWith("avc3") -> VideoCodec.H264
                else -> VideoCodec.Other
            }
        }

    val audioCodec: AudioCodec
        get() {
            val c = acodec.orEmpty()
            return when {
                c.startsWith("opus") -> AudioCodec.Opus
                c.startsWith("mp4a") -> AudioCodec.Aac
                else -> AudioCodec.Other
            }
        }

    /**
     * Resolution as YouTube labels it: the number in notes like "1080p60";
     * otherwise the shorter side, so vertical videos get the familiar label.
     */
    val resolution: Int?
        get() {
            formatNote?.let { note ->
                val digits = note.takeWhile { it in '0'..'9' }
                if (digits.isNotEmpty() && note.startsWith("p", digits.length)) {
                    digits.toIntOrNull()?.let { return it }
                }
            }
            val w = width
            val h = height
            return if (w != null && h != null) minOf(w, h) else h
        }

    companion object {
        /** Reads one entry of yt-dlp's "formats" list. Unknown or odd fields are skipped, never fatal. */
        fun from(o: JsonObject): Format? {
            val id = o.string("format_id") ?: return null
            val drm = o["has_drm"]
            val drmTrue = (drm as? JsonPrimitive)?.booleanOrNull == true
            val drmFalse = drm == null || drm is JsonNull || (drm as? JsonPrimitive)?.booleanOrNull == false
            return Format(
                formatId = id,
                ext = o.string("ext").orEmpty(),
                vcodec = o.string("vcodec"),
                acodec = o.string("acodec"),
                height = o.number("height")?.toInt(),
                width = o.number("width")?.toInt(),
                fps = o.number("fps"),
                tbr = o.number("tbr"),
                dynamicRange = o.string("dynamic_range"),
                protocol = o.string("protocol").orEmpty(),
                formatNote = o.string("format_note"),
                languagePreference = o.number("language_preference")?.toInt(),
                audioChannels = o.number("audio_channels")?.toInt(),
                filesize = o.number("filesize")?.toLong(),
                filesizeApprox = o.number("filesize_approx")?.toLong(),
                quality = o.number("quality"),
                drm = drmTrue,
                drmUnclear = !drmTrue && !drmFalse,
            )
        }

        fun listFrom(formats: JsonElement?): List<Format> =
            (formats as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::from) }.orEmpty()
    }
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.number(key: String): Double? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
