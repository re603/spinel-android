package app.spinel.downloader.core

import kotlin.math.roundToLong

/**
 * The quality rule: which of YouTube's streams to take for a chosen resolution.
 *
 * The user picks only a resolution. At that resolution the video stream is
 * chosen by highest frame rate, then Premium "enhanced bitrate", then best
 * codec (AV1, VP9, H.264), then highest bitrate. Streams are always copied,
 * so the container is whichever one holds the two streams untouched.
 */
data class SelectOptions(
    /** Allow HDR streams. Off by default: HDR looks washed out on SDR displays. */
    val hdr: Boolean = false,
    /** Editor-friendly: prefer YouTube's own H.264 + AAC (MP4) where it exists. */
    val editor: Boolean = false,
)

data class Choice(
    /** Resolution as YouTube labels it (1080 for "1080p"). */
    val resolution: Int,
    val videoId: String,
    val audioId: String?,
    val vcodec: VideoCodec,
    val acodec: AudioCodec?,
    val fps: Int,
    val hdr: Boolean,
    /** Container that holds both streams without re-encoding. */
    val container: String,
    /** Download size in bytes when YouTube states it. */
    val size: Long?,
    /**
     * True when editor mode was asked for but the streams are not H.264 + AAC,
     * so the file must be converted after download.
     */
    val needsConversion: Boolean,
)

data class AudioChoice(
    val audioId: String,
    val acodec: AudioCodec,
    /** Extension of the stream as YouTube serves it ("webm", "m4a"). */
    val ext: String,
    val kbps: Long,
    val size: Long?,
)

object Select {
    /** The last of the greatest elements, so that ties resolve the same way everywhere. */
    private fun <T> Iterable<T>.best(order: Comparator<T>): T? {
        var top: T? = null
        for (item in this) {
            val current = top
            if (current == null || order.compare(item, current) >= 0) top = item
        }
        return top
    }

    /**
     * Video-only streams that may be offered, honouring the HDR setting.
     * HLS variants are used only when nothing else exists; if a video has no
     * SDR stream at all, HDR is offered regardless of the setting.
     */
    private fun videoPool(formats: List<Format>, opts: SelectOptions): List<Format> {
        val all = formats.filter { it.isVideoOnly && it.resolution != null && !it.drm }
        val direct = all.filter { it.usable }
        val pool = direct.ifEmpty { all.filter { it.hls } }
        if (opts.hdr) return pool
        return pool.filter { !it.isHdr }.ifEmpty { pool }
    }

    /** Resolutions on offer, highest first. */
    fun resolutions(formats: List<Format>, opts: SelectOptions = SelectOptions()): List<Int> =
        videoPool(formats, opts).mapNotNull { it.resolution }.distinct().sortedDescending()

    private val audioOrder = compareBy<Format>(
        // Stereo before surround (surround tracks play and import less
        // reliably), then YouTube's own quality tier, then codec (Opus, AAC,
        // others), then bitrate.
        { (it.audioChannels ?: 2) <= 2 },
        { ((it.quality ?: 0.0) * 10).roundToLong() },
        { it.audioCodec },
        { it.kbps },
    )

    private fun bestAudio(formats: List<Format>, want: AudioCodec?): Format? {
        val all = formats.filter { it.isAudioOnly }
        // Original-language track only (dubbed tracks have a lower preference).
        val topLang = all.mapNotNull { it.languagePreference }.maxOrNull()
        val lang = all.filter { topLang == null || it.languagePreference == topLang }
        val noHls = lang.filter { it.usable }.ifEmpty { lang }
        val pool = noHls.filter { !it.drc }.ifEmpty { noHls }
        return pool.filter { want == null || it.audioCodec == want }.best(audioOrder)
    }

    /**
     * The audio stream for an audio-only download. [preferAac] asks for
     * YouTube's own AAC stream (editors import it); otherwise the best one.
     */
    fun chooseAudio(formats: List<Format>, preferAac: Boolean): AudioChoice? {
        val aac = if (preferAac) bestAudio(formats, AudioCodec.Aac) else null
        val f = aac ?: bestAudio(formats, null) ?: return null
        return AudioChoice(f.formatId, f.audioCodec, f.ext, f.kbps, f.size)
    }

    private fun container(video: Format, audio: Format?): String = when {
        // MP4 whenever the video stream is an MP4 one (H.264 or AV1): MP4 also
        // carries Opus, so the common AV1 + Opus pair needs no MKV. VP9 comes
        // in WebM, which takes only Opus/Vorbis audio; anything else goes to MKV.
        video.ext == "mp4" -> "mp4"
        video.ext == "webm" && (audio == null || audio.ext == "webm") -> "webm"
        else -> "mkv"
    }

    private val videoOrder =
        compareBy<Format>({ it.fpsRounded }, { it.premium }, { it.videoCodec }, { it.kbps })

    /**
     * Picks the streams for [resolution] (`null` means the best available).
     * A resolution the video does not have falls back to its highest.
     */
    fun choose(formats: List<Format>, resolution: Int?, opts: SelectOptions = SelectOptions()): Choice? {
        val pool = videoPool(formats, opts)
        val available = resolutions(formats, opts)
        val target = resolution?.takeIf { it in available } ?: available.firstOrNull() ?: return null
        val atTarget = pool.filter { it.resolution == target }

        var video = atTarget.best(videoOrder) ?: return null
        var wantAudio: AudioCodec? = null
        var needsConversion = false

        if (opts.editor) {
            // YouTube's own H.264 stream, untouched, when this resolution has one.
            val h264 = atTarget
                .filter { it.videoCodec == VideoCodec.H264 && !it.isHdr }
                .best(compareBy({ it.fpsRounded }, { it.kbps }))
            if (h264 != null) {
                video = h264
                wantAudio = AudioCodec.Aac
            } else {
                needsConversion = true
            }
        }

        val audio = bestAudio(formats, wantAudio) ?: bestAudio(formats, null)
        if (opts.editor && audio != null && audio.audioCodec != AudioCodec.Aac) needsConversion = true

        val videoSize = video.size
        val size = when {
            videoSize == null -> null
            audio == null -> videoSize
            else -> audio.size?.let { videoSize + it }
        }
        return Choice(
            resolution = target,
            videoId = video.formatId,
            audioId = audio?.formatId,
            vcodec = video.videoCodec,
            acodec = audio?.audioCodec,
            fps = video.fpsRounded,
            hdr = video.isHdr,
            container = container(video, audio),
            size = size,
            needsConversion = needsConversion,
        )
    }
}
