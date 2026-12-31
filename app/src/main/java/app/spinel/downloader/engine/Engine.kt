package app.spinel.downloader.engine

import android.content.Context
import android.util.Log
import app.spinel.downloader.core.ConvertTarget
import app.spinel.downloader.core.Errors
import app.spinel.downloader.core.YtError
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

enum class Stage {
    /** Analysing the link (playlist items and stale analyses). */
    Preparing,
    Downloading,
    Merging,
    Converting,
}

data class Progress(
    val stage: Stage,
    /** Bytes fetched so far across all streams of this download. */
    val downloaded: Long = 0,
    val total: Long? = null,
    /** Bytes per second. */
    val speed: Double? = null,
    /** Seconds left for the stream being fetched. */
    val eta: Double? = null,
    /** 0.0–1.0 while converting. */
    val fraction: Double? = null,
)

/** Where first-run preparation stands. */
sealed interface Setup {
    data object Idle : Setup
    data class Working(val step: String) : Setup
    data object Ready : Setup
    data class Failed(val message: String) : Setup
}

data class Versions(val ytdlp: String, val ffmpeg: String, val runtime: String)

/**
 * Runs yt-dlp and ffmpeg. Both ship inside the app as native programs;
 * yt-dlp itself is a small file that is replaced whenever a newer release
 * exists. Output is consumed through templates, never scraped from text
 * meant for people.
 */
class Engine(private val context: Context, private val auth: Auth) {
    private val bin = File(context.applicationInfo.nativeLibraryDir)
    private val base = File(context.noBackupFilesDir, YoutubeDL.baseName)
    private val packages = File(base, "packages")
    private val python = File(bin, "libpython.so")
    private val ffmpeg = File(bin, "libffmpeg.so")
    private val runtime = File(bin, "libqjs.so")
    private val ytdlp = File(File(base, YoutubeDL.ytdlpDirName), YoutubeDL.ytdlpBin)
    private val tmp = File(context.cacheDir, "tmp")
    private val cache = File(context.cacheDir, "yt-dlp")
    private val plugins = File(base, "plugins")
    private val unpackedRoot = File(base, "yt-dlp-files")

    /** What Python is given to run: yt-dlp unpacked, or the packed file when unpacking failed. */
    @Volatile private var program: File = ytdlp
    private val prefs = context.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private val runId = AtomicLong()

    private val setupState = MutableStateFlow<Setup>(Setup.Idle)
    val setup: StateFlow<Setup> = setupState.asStateFlow()

    private val setupLock = Mutex()
    private val updateLock = Mutex()
    private var lastUpdateCheck = 0L

    private val environment: Map<String, String> by lazy {
        val pythonHome = File(packages, "python/usr").path
        mapOf(
            "LD_LIBRARY_PATH" to "$pythonHome/lib:${File(packages, "ffmpeg/usr/lib").path}",
            "SSL_CERT_FILE" to "$pythonHome/etc/tls/cert.pem",
            "PATH" to "${System.getenv("PATH")}:${bin.path}",
            "PYTHONHOME" to pythonHome,
            "HOME" to pythonHome,
            "TMPDIR" to tmp.path,
            "PYTHONIOENCODING" to "utf-8",
        )
    }

    // ------------------------------------------------------------ set-up

    /**
     * Unpacks the bundled tools on first use and, the very first time,
     * fetches the current yt-dlp: the copy inside the app is only a starting
     * point and too old for YouTube by the time anyone installs it.
     */
    suspend fun ensure(): Boolean = setupLock.withLock {
        if (setupState.value == Setup.Ready) return true
        try {
            val firstRun = !File(packages, "python").exists() || !File(packages, "ffmpeg").exists()
            if (firstRun) setupState.value = Setup.Working("Unpacking the download tools…")
            withContext(Dispatchers.IO) {
                tmp.deleteRecursively()
                tmp.mkdirs()
                cache.mkdirs()
                YoutubeDL.init(context)
                FFmpeg.init(context)
                installPlugin()
                trimKeptPlayers()
            }
            if (prefs.getString(KEY_VERSION, null) == null) {
                setupState.value = Setup.Working("Getting the latest download engine…")
                update(force = true)
            }
            withContext(Dispatchers.IO) { unpack(removeOld = true) }
            setupState.value = Setup.Ready
            true
        } catch (e: Exception) {
            Log.w(TAG, "Set-up failed", e)
            setupState.value = Setup.Failed(
                if (e is UpdateFailed) "Could not get the download engine."
                else "The download tools could not be unpacked. Free some storage space.",
            )
            false
        }
    }

    /**
     * Puts the app's own yt-dlp add-on in place: it keeps the result of
     * taking YouTube's player script apart, which otherwise costs many
     * seconds for every single video.
     */
    private fun installPlugin() {
        val target = File(plugins, "spinel/yt_dlp_plugins/extractor/kept_player.py")
        val source = context.assets.open("engine/kept_player.py").use { it.readBytes() }
        if (target.exists() && target.readBytes().contentEquals(source)) return
        target.parentFile?.mkdirs()
        target.writeBytes(source)
    }

    /**
     * yt-dlp arrives as one packed file, which Python has to compile afresh
     * at every start. Unpacked into plain files, Python keeps the compiled
     * form next to them and every start is shorter. If anything goes wrong
     * here the packed file stays in use.
     */
    private fun unpack(removeOld: Boolean) {
        try {
            val target = File(unpackedRoot, "${ytdlp.length()}-${ytdlp.lastModified()}")
            if (!File(target, "__main__.py").exists()) {
                val work = File(unpackedRoot, target.name + ".part")
                work.deleteRecursively()
                val inside = work.canonicalPath + File.separator
                ytdlp.inputStream().buffered().use { raw ->
                    // The file begins with a line for Unix shells; the archive follows it.
                    val head = ByteArray(1024)
                    raw.mark(head.size)
                    var read = 0
                    while (read < head.size) {
                        val n = raw.read(head, read, head.size - read)
                        if (n < 0) break
                        read += n
                    }
                    val start = (0..read - 4).firstOrNull {
                        head[it] == 'P'.code.toByte() && head[it + 1] == 'K'.code.toByte() &&
                            head[it + 2] == 3.toByte() && head[it + 3] == 4.toByte()
                    } ?: throw IOException("No archive in the file")
                    raw.reset()
                    var skipped = 0L
                    while (skipped < start) skipped += raw.skip(start - skipped).also { if (it <= 0) throw IOException("Short file") }
                    ZipInputStream(raw).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            val out = File(work, entry.name)
                            if (!out.canonicalPath.startsWith(inside)) throw IOException("Entry outside the folder")
                            if (entry.isDirectory) {
                                out.mkdirs()
                                continue
                            }
                            out.parentFile?.mkdirs()
                            out.outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
                if (!File(work, "__main__.py").exists() || !File(work, "yt_dlp/YoutubeDL.py").exists()) {
                    throw IOException("The unpacked files are incomplete")
                }
                target.deleteRecursively()
                if (!work.renameTo(target)) throw IOException("Could not put the unpacked files in place")
            }
            program = target
            if (removeOld) unpackedRoot.listFiles()?.filter { it != target }?.forEach { it.deleteRecursively() }
        } catch (e: Exception) {
            Log.w(TAG, "Could not unpack yt-dlp; using the packed file", e)
            program = ytdlp
        }
    }

    /** Kept players are large; only the newest few are of any use. */
    private fun trimKeptPlayers() {
        File(cache, "challenge-solver").listFiles { file -> file.name.startsWith("player") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(KEPT_PLAYERS)
            ?.forEach { it.delete() }
    }

    private class UpdateFailed(message: String, cause: Throwable? = null) : Exception(message, cause)

    /**
     * Looks for a newer yt-dlp and installs it; true when one was installed.
     * Without [force] the check is skipped when one was made in the last ten
     * minutes. Throws when the check itself was not possible.
     */
    suspend fun update(force: Boolean): Boolean = updateLock.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheck < 10 * 60_000) return false
        withContext(Dispatchers.IO) {
            try {
                val tag = latestTag()
                val wanted = get("$RELEASES/download/$tag/SHA2-256SUMS").decodeToString().lineSequence()
                    .map { it.trim().split(Regex("\\s+")) }
                    .firstOrNull { it.size == 2 && it[1].removePrefix("*") == "yt-dlp" }?.get(0)?.lowercase()
                    ?: throw UpdateFailed("The release has no checksum for yt-dlp.")
                lastUpdateCheck = System.currentTimeMillis()
                if (ytdlp.exists() && sha256(ytdlp) == wanted) {
                    prefs.edit().putString(KEY_VERSION, tag).apply()
                    return@withContext false
                }
                val fresh = File(ytdlp.parentFile, "yt-dlp.new")
                fresh.parentFile?.mkdirs()
                download("$RELEASES/download/$tag/yt-dlp", fresh)
                if (sha256(fresh) != wanted) {
                    fresh.delete()
                    throw UpdateFailed("The downloaded engine did not match its checksum.")
                }
                // Running downloads keep the old file open and are not disturbed.
                if (!fresh.renameTo(ytdlp)) {
                    fresh.copyTo(ytdlp, overwrite = true)
                    fresh.delete()
                }
                prefs.edit().putString(KEY_VERSION, tag).apply()
                // Older unpacked copies stay until the next start: a running download may be using one.
                unpack(removeOld = false)
                true
            } catch (e: UpdateFailed) {
                throw e
            } catch (e: Exception) {
                throw UpdateFailed("Could not check for a newer download engine.", e)
            }
        }
    }

    /** The newest release's name, read from where the "latest" address leads. */
    private fun latestTag(): String {
        val connection = (URL("$RELEASES/latest").openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "HEAD"
        }
        try {
            val location = connection.getHeaderField("Location").orEmpty()
            val tag = location.substringAfterLast("/tag/", "")
            if (connection.responseCode !in 300..399 || tag.isEmpty() || !tag.all { it.isLetterOrDigit() || it in ".-_" }) {
                throw UpdateFailed("Could not find the latest release.")
            }
            return tag
        } finally {
            connection.disconnect()
        }
    }

    private fun open(address: String): HttpURLConnection =
        (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            if (responseCode != 200) {
                disconnect()
                throw UpdateFailed("The server answered $responseCode.")
            }
        }

    private fun get(address: String): ByteArray = open(address).run {
        try {
            inputStream.use { it.readBytes() }
        } finally {
            disconnect()
        }
    }

    private fun download(address: String, target: File) = open(address).run {
        try {
            inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        } finally {
            disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun versions() = Versions(
        ytdlp = prefs.getString(KEY_VERSION, null) ?: "built-in",
        ffmpeg = "7.1",
        runtime = "QuickJS",
    )

    // ------------------------------------------------------------ yt-dlp

    /**
     * A temporary plain-text cookie file for one yt-dlp run. yt-dlp refreshes
     * the cookies in it, so they are stored again (encrypted) before it is deleted.
     */
    private inner class CookieFile(text: String) {
        val file = File(tmp, "c-${runId.incrementAndGet()}.txt").apply {
            parentFile?.mkdirs()
            writeText(text)
        }

        fun close() {
            runCatching { auth.refresh(file.readText()) }
            file.delete()
        }
    }

    private suspend fun ytdlp(args: List<String>, onLine: ((String) -> Unit)? = null): Output {
        val cookies = auth.cookies()?.let { CookieFile(it) }
        val command = buildList {
            add(python.path)
            add(program.path)
            addAll(listOf("--no-js-runtimes", "--js-runtimes", "quickjs:${runtime.path}"))
            addAll(listOf("--ignore-config", "--no-update", "--encoding", "utf-8"))
            addAll(listOf("--cache-dir", cache.path, "--ffmpeg-location", ffmpeg.path))
            addAll(listOf("--no-plugin-dirs", "--plugin-dirs", plugins.path))
            if (cookies != null) addAll(listOf("--cookies", cookies.file.path))
            addAll(args)
        }
        try {
            tmp.mkdirs()
            return Runner.run(command, environment, tmp, onLine)
        } catch (e: java.io.IOException) {
            throw YtError.Other("Could not start the download engine. Restart the app and try again.")
        } finally {
            cookies?.close()
        }
    }

    private fun parse(output: Output): JsonObject {
        if (output.code != 0) throw Errors.classify(output.stderr)
        return try {
            Json.parseToJsonElement(output.stdout) as JsonObject
        } catch (_: Exception) {
            throw YtError.Other("The download engine gave an unreadable answer. Try again.")
        }
    }

    /**
     * yt-dlp's full description of one video, parsed, and the file it was
     * saved to (kept so a download can start without analysing again).
     */
    suspend fun videoInfo(url: String): Pair<JsonObject, File> {
        suspend fun once(): Pair<JsonObject, File> {
            val arguments = listOf("--no-playlist", "-J", "--", url)
            var output = ytdlp(arguments)
            if (output.code != 0 && Errors.noStreams(output.stderr)) {
                // The streams could not be read. That happens when what was
                // kept about YouTube's player no longer fits; the kept copy
                // has been dropped by now, so a second run starts afresh.
                output = ytdlp(arguments)
                if (output.code != 0 && Errors.noStreams(output.stderr)) throw YtError.Other(Errors.NO_STREAMS)
            }
            val info = parse(output)
            val file = File(tmp, "info-${runId.incrementAndGet()}.json")
            withContext(Dispatchers.IO) { file.writeText(output.stdout) }
            return info to file
        }
        return try {
            once()
        } catch (e: YtError.SignInRequired) {
            // While signed in, YouTube now and then refuses one request among
            // several at once; the same request passes a moment later.
            if (!auth.signedIn.value) throw e
            delay(3000)
            once()
        }
    }

    /** Lists a playlist without analysing each video (fast). */
    suspend fun playlistInfo(url: String): JsonObject = parse(ytdlp(listOf("--flat-playlist", "-J", "--", url)))

    /**
     * Downloads the chosen streams into [outputStem].<ext> and merges them
     * without re-encoding. Returns the finished file.
     */
    suspend fun download(
        infoJson: File,
        args: List<String>,
        outputStem: File,
        total: Long?,
        onProgress: (Progress) -> Unit,
    ): File {
        // A literal "%" in the name would be read as a template field.
        val template = outputStem.path.replace("%", "%%") + ".%(ext)s"
        val command = buildList {
            addAll(listOf("--load-info-json", infoJson.path))
            addAll(args)
            addAll(listOf("-o", template, "--no-overwrites", "--no-mtime", "--concurrent-fragments", "4"))
            addAll(listOf("--newline", "--progress", "--progress-delta", "0.25"))
            addAll(listOf("--progress-template", PROGRESS_TEMPLATE))
            addAll(listOf("--progress-template", "postprocess:POST|%(progress.status)s|%(progress.postprocessor)s"))
            addAll(listOf("--print", "after_move:DONE|%(filepath)s"))
        }
        var done: String? = null
        val other = StringBuilder()
        val perStream = LinkedHashMap<String, Long>()
        val output = ytdlp(command) { line ->
            val parts = line.split('|')
            when (parts[0]) {
                "PROG" -> {
                    val id = parts.getOrNull(2).orEmpty()
                    val bytes = parts.getOrNull(3)?.toDoubleOrNull()?.toLong() ?: 0L
                    perStream[id] = maxOf(perStream[id] ?: 0L, bytes)
                    onProgress(
                        Progress(
                            stage = Stage.Downloading,
                            downloaded = perStream.values.sum(),
                            total = total,
                            speed = parts.getOrNull(4)?.toDoubleOrNull(),
                            eta = parts.getOrNull(5)?.toDoubleOrNull(),
                        ),
                    )
                }
                "POST" -> onProgress(Progress(Stage.Merging, perStream.values.sum(), total))
                "DONE" -> done = line.removePrefix("DONE|")
                else -> if (other.length < 64_000) other.appendLine(line)
            }
        }
        if (output.code != 0) throw Errors.classify(other.toString())
        val file = done?.let(::File) ?: throw YtError.Other("The download ended without a file. Try again.")
        if (file.exists()) return file
        // yt-dlp reports success but leaves the video and the audio as two
        // files when it could not run ffmpeg itself: join them here.
        return join(outputStem, file)
    }

    // ------------------------------------------------------------ ffmpeg

    private suspend fun ffmpeg(args: List<String>, onLine: ((String) -> Unit)? = null): Output = try {
        tmp.mkdirs()
        Runner.run(listOf(ffmpeg.path) + args, environment, tmp, onLine)
    } catch (e: java.io.IOException) {
        throw YtError.Other("Could not start the video tools. Restart the app and try again.")
    }

    private fun lastLine(text: String) = text.lines().lastOrNull { it.isNotBlank() } ?: "unknown error"

    private suspend fun join(stem: File, expected: File): File {
        val missing = YtError.Other("The download ended without a file. Try again.")
        val prefix = stem.name + ".f"
        val parts = stem.parentFile?.listFiles { f ->
            f.name.startsWith(prefix) && f.name.getOrNull(prefix.length)?.isDigit() == true &&
                ".part" !in f.name && !f.name.endsWith(".ytdl")
        }?.sortedBy { it.name }.orEmpty()
        if (parts.size < 2) throw missing
        val working = File(stem.path + ".temp." + expected.extension.ifEmpty { "mkv" })
        val args = buildList {
            addAll(listOf("-hide_banner", "-nostdin", "-y", "-loglevel", "error"))
            parts.forEach { addAll(listOf("-i", it.path)) }
            // Video first, then audio, whichever file each is in.
            for (kind in listOf("v", "a")) parts.indices.forEach { addAll(listOf("-map", "$it:$kind?")) }
            addAll(listOf("-c", "copy"))
            if (expected.extension == "mp4") addAll(listOf("-movflags", "+faststart"))
            add(working.path)
        }
        val output = ffmpeg(args)
        if (output.code != 0) {
            working.delete()
            throw YtError.Other("Joining video and audio failed: ${lastLine(output.stderr)}")
        }
        if (!working.renameTo(expected)) throw missing
        parts.forEach { it.delete() }
        return expected
    }

    /**
     * Converts [input] to [output] for editors. [copyAudio] keeps the audio
     * stream as it is (used when it is already AAC). [onProgress] receives 0.0–1.0.
     */
    suspend fun convert(
        input: File,
        output: File,
        target: ConvertTarget,
        copyAudio: Boolean,
        duration: Double?,
        onProgress: (Double) -> Unit,
    ) {
        val args = buildList {
            addAll(listOf("-hide_banner", "-nostdin", "-y", "-i", input.path))
            addAll(listOf("-map", "0:v:0", "-map", "0:a:0?", "-map_metadata", "-1"))
            when (target) {
                ConvertTarget.H264 -> {
                    // CRF 17 is visually transparent for YouTube's streams; the preset only trades
                    // encoding time against file size, and time matters most on a phone.
                    addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "17", "-pix_fmt", "yuv420p"))
                    addAll(if (copyAudio) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "256k"))
                    addAll(listOf("-movflags", "+faststart"))
                }
                ConvertTarget.ProRes -> {
                    addAll(listOf("-c:v", "prores_ks", "-profile:v", "3", "-vendor", "apl0", "-pix_fmt", "yuv422p10le"))
                    addAll(listOf("-c:a", "pcm_s16le"))
                }
            }
            // Constant frame rate and standard SDR colour tags, as editors expect.
            addAll(listOf("-fps_mode", "cfr"))
            addAll(listOf("-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709"))
            addAll(listOf("-progress", "pipe:1", "-nostats", "-loglevel", "error"))
            add(output.path)
        }
        val errors = StringBuilder()
        val result = try {
            ffmpeg(args) { line ->
                // "out_time_us=12345678" (microseconds of output written so far)
                if (line.startsWith("out_time_us=")) {
                    val us = line.substringAfter('=').trim().toDoubleOrNull()
                    if (us != null && duration != null && duration > 0) {
                        onProgress((us / 1_000_000.0 / duration).coerceIn(0.0, 1.0))
                    }
                } else if ('=' !in line && errors.length < 8_000) {
                    errors.appendLine(line)
                }
            }
        } catch (e: Throwable) {
            output.delete()
            throw e
        }
        if (result.code != 0) {
            output.delete()
            throw YtError.Other("The conversion failed: ${lastLine(errors.toString())}")
        }
    }

    companion object {
        private const val RELEASES = "https://github.com/yt-dlp/yt-dlp/releases"
        private const val KEY_VERSION = "ytdlp_version"
        private const val TAG = "Spinel"
        private const val KEPT_PLAYERS = 3
        private const val PROGRESS_TEMPLATE =
            "download:PROG|%(progress.status)s|%(info.format_id)s|%(progress.downloaded_bytes)s|%(progress.speed)s|%(progress.eta)s"
    }
}
