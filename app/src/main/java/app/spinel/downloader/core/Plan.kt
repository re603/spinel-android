package app.spinel.downloader.core

enum class AudioFormat { Original, Mp3, Wav }

/** What a file is converted to after download, when a conversion is needed. */
enum class ConvertTarget(val extension: String) {
    /** H.264 at a visually transparent quality, AAC audio, MP4. */
    H264("mp4"),

    /** ProRes 422 HQ, uncompressed PCM audio, MOV. Very large files. */
    ProRes("mov"),
}

/** The settings that decide what is downloaded. */
data class PlanSettings(
    val hdr: Boolean = false,
    val prores: Boolean = false,
    val audioFormat: AudioFormat = AudioFormat.Original,
)

/** Everything decided about one download before it starts. */
data class Plan(
    /** "1080p" or "Audio". */
    val label: String,
    /** "AV1 · 60 fps · MP4" */
    val detail: String,
    /** What yt-dlp is asked to fetch. */
    val args: List<String>,
    /** Extension of the finished file. */
    val ext: String,
    /** Size of the finished file when YouTube states it; unknown when the file is converted. */
    val total: Long?,
    /** Bytes to download, which a conversion does not change. */
    val fetch: Long? = total,
    /** Conversion after download, if any. */
    val convert: ConvertTarget? = null,
    /** While converting, the audio is kept as it is (it is already AAC). */
    val copyAudio: Boolean = false,
    val resolution: Int? = null,
)

object Planner {
    private fun videoArgs(c: Choice): List<String> {
        val formats = if (c.audioId != null) "${c.videoId}+${c.audioId}" else c.videoId
        return listOf("-f", formats, "--merge-output-format", c.container)
    }

    fun video(formats: List<Format>, resolution: Int?, settings: PlanSettings, editor: Boolean): Plan? {
        val hdr = settings.hdr
        val prores = editor && settings.prores
        // A conversion starts from the best streams, not from the H.264 one.
        val choice = Select.choose(formats, resolution, SelectOptions(hdr, editor && !prores)) ?: return null
        val fps = "${choice.fps} fps"
        val label = "${choice.resolution}p"

        if (prores) {
            return Plan(
                label = label,
                detail = joinDots("ProRes 422 HQ", fps, "MOV"),
                args = videoArgs(choice),
                ext = "mov",
                total = null,
                fetch = choice.size,
                convert = ConvertTarget.ProRes,
                resolution = choice.resolution,
            )
        }
        if (editor && choice.needsConversion) {
            // No H.264 stream at this resolution: convert the best one.
            val best = Select.choose(formats, choice.resolution, SelectOptions(hdr, false)) ?: return null
            return Plan(
                label = label,
                detail = joinDots("H.264", fps, "MP4"),
                args = videoArgs(best),
                ext = "mp4",
                total = null,
                fetch = best.size,
                convert = ConvertTarget.H264,
                copyAudio = best.acodec == AudioCodec.Aac,
                resolution = choice.resolution,
            )
        }
        return Plan(
            label = label,
            detail = joinDots(
                choice.vcodec.label,
                fps,
                if (choice.hdr) "HDR" else "",
                choice.container.uppercase(),
            ),
            args = videoArgs(choice),
            ext = choice.container,
            total = choice.size,
            resolution = choice.resolution,
        )
    }

    fun audio(formats: List<Format>, settings: PlanSettings, editor: Boolean): Plan? {
        val a = Select.chooseAudio(formats, editor) ?: return null
        val kbps = "${a.kbps} kbps"
        val args = mutableListOf("-f", a.audioId)
        fun convertTo(format: String) {
            args += listOf("-x", "--audio-format", format, "--audio-quality", "0")
        }
        // Editor-friendly: YouTube's AAC stream as M4A when there is one, else WAV.
        val wanted = when {
            editor && a.acodec == AudioCodec.Aac -> AudioFormat.Original
            editor -> AudioFormat.Wav
            else -> settings.audioFormat
        }
        val detail: String
        val ext: String
        var total: Long? = null
        when (wanted) {
            AudioFormat.Mp3 -> {
                convertTo("mp3")
                detail = "MP3"
                ext = "mp3"
            }
            AudioFormat.Wav -> {
                convertTo("wav")
                detail = "WAV"
                ext = "wav"
            }
            AudioFormat.Original -> {
                total = a.size
                when (a.acodec) {
                    AudioCodec.Opus -> {
                        // Copies the Opus stream out of its WebM wrapper.
                        args += "-x"
                        detail = joinDots("Opus", kbps)
                        ext = "opus"
                    }
                    AudioCodec.Aac -> {
                        detail = joinDots("AAC", kbps, "M4A")
                        ext = "m4a"
                    }
                    AudioCodec.Other -> {
                        detail = kbps
                        ext = a.ext
                    }
                }
            }
        }
        return Plan(label = "Audio", detail = detail, args = args, ext = ext, total = total)
    }
}

/** One line of the quality list, as the interface shows it. */
data class Offer(
    val resolution: Int,
    /** "AV1 · 60 fps · MP4" */
    val detail: String,
    val size: Long?,
    /** The file is converted after download (takes time, size not known). */
    val converts: Boolean,
)

data class AudioOffer(val detail: String, val size: Long?)

object Offers {
    fun video(formats: List<Format>, settings: PlanSettings, editor: Boolean): List<Offer> =
        Select.resolutions(formats, SelectOptions(settings.hdr, editor)).mapNotNull { r ->
            Planner.video(formats, r, settings, editor)?.let { Offer(r, it.detail, it.total, it.convert != null) }
        }

    fun audio(formats: List<Format>, settings: PlanSettings, editor: Boolean): AudioOffer? =
        Planner.audio(formats, settings, editor)?.let { AudioOffer(it.detail, it.total) }
}
