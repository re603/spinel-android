package app.spinel.downloader.engine

import android.os.SystemClock
import app.spinel.downloader.Spinel
import app.spinel.downloader.core.Format
import app.spinel.downloader.core.Planner
import app.spinel.downloader.core.YtError
import app.spinel.downloader.core.number
import app.spinel.downloader.core.safeName
import app.spinel.downloader.core.string
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** What is remembered about an analysed video until it is downloaded. */
class Analysed(
    val id: String,
    val title: String,
    val channel: String,
    val duration: Double?,
    val formats: List<Format>,
    /** yt-dlp's description, saved so the download does not analyse again. */
    val infoJson: File,
    private val at: Long = SystemClock.elapsedRealtime(),
) {
    /** YouTube's stream addresses stop working after about six hours. */
    val fresh get() = SystemClock.elapsedRealtime() - at < 4 * 3600_000L && infoJson.exists()
}

class PlaylistEntry(val id: String, val title: String, val duration: Double?)
class Playlist(val title: String, val entries: List<PlaylistEntry>)

/** Analyses links and remembers the results for the downloads that follow. */
class Analyzer(private val engine: Engine) {
    private val videos = ConcurrentHashMap<String, Analysed>()

    fun known(id: String): Analysed? = videos[id]?.takeIf { it.fresh }

    suspend fun video(url: String): Analysed {
        val (info, file) = engine.videoInfo(url)
        val video = Analysed(
            id = info.string("id").orEmpty(),
            title = info.string("title").orEmpty(),
            channel = info.string("channel") ?: info.string("uploader").orEmpty(),
            duration = info.number("duration"),
            formats = Format.listFrom(info["formats"]),
            infoJson = file,
        )
        videos.put(video.id, video)?.infoJson?.delete()
        return video
    }

    /** Lists a playlist quickly; each video is analysed only when its download starts. */
    suspend fun playlist(url: String): Playlist {
        val info = engine.playlistInfo(url)
        val entries = (info["entries"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.string("id") ?: return@mapNotNull null
            val title = o.string("title").orEmpty()
            // Deleted and private videos are listed without a usable title.
            if (id.length != 11 || title == "[Deleted video]" || title == "[Private video]") null
            else PlaylistEntry(id, title, o.number("duration"))
        }
        return Playlist(info.string("title") ?: "Playlist", entries)
    }
}

data class Request(
    val id: String,
    val url: String,
    /** `null`: the best the video has. */
    val resolution: Int?,
    val editor: Boolean,
    val audioOnly: Boolean,
    /** Playlist downloads: sub-folder name and position in the playlist. */
    val folder: String? = null,
    val index: Int? = null,
)

enum class JobState { Queued, Preparing, Downloading, Merging, Converting, Done, Failed, Cancelled }

data class Job(
    val key: String,
    val request: Request,
    val title: String,
    /** "1080p", "Audio", "Best" */
    val label: String,
    val detail: String,
    val total: Long?,
    /** Bytes to download when that is not the finished file's size (conversions). */
    val fetch: Long? = null,
    val state: JobState = JobState.Queued,
    val downloaded: Long = 0,
    val speed: Double? = null,
    val eta: Double? = null,
    val fraction: Double? = null,
    val file: SavedFile? = null,
    val error: String? = null,
    /** The failure was YouTube asking for sign-in. */
    val needsSignIn: Boolean = false,
    /** Already retried once after updating the download engine. */
    val retried: Boolean = false,
) {
    val active get() = state.ordinal <= JobState.Converting.ordinal
    val finished get() = state == JobState.Done || state == JobState.Cancelled
}

/** The download queue: a few at a time, in the order they were added. */
class DownloadQueue(private val app: Spinel, private val analyzer: Analyzer) {
    private val state = MutableStateFlow<List<Job>>(emptyList())
    val jobs: StateFlow<List<Job>> = state.asStateFlow()

    private val slots = Semaphore(PARALLEL)
    private val running = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private var counter = 0

    /** Called when the first download starts, so the app can keep running in the background. */
    var onWork: () -> Unit = {}

    private fun patch(key: String, change: (Job) -> Job) =
        state.update { list -> list.map { if (it.key == key) change(it) else it } }

    private fun find(key: String) = state.value.firstOrNull { it.key == key }

    /** Adds downloads on top of the list, in the given order, and starts them in that order. */
    fun enqueue(added: List<Job>) {
        val fresh = added.map { it.copy(key = "job-${++counter}", state = JobState.Queued) }
        state.update { fresh + it }
        fresh.forEach { run(it.key) }
    }

    fun newJob(request: Request, title: String, label: String, detail: String, total: Long?) =
        Job(key = "", request = request, title = title, label = label, detail = detail, total = total)

    fun cancel(key: String) {
        running[key]?.cancel()
    }

    fun remove(key: String) {
        cancel(key)
        state.update { list -> list.filter { it.key != key } }
    }

    fun clearFinished() = state.update { list -> list.filter { !it.finished } }

    fun retryFailed() = state.value.filter { it.state == JobState.Failed }.forEach { run(it.key) }

    /** After signing in: the downloads that were waiting for it start again. */
    fun retrySignIn() = state.value.filter { it.state == JobState.Failed && it.needsSignIn }.forEach { run(it.key) }

    fun run(key: String) {
        val job = find(key) ?: return
        if (running[key]?.isActive == true) return
        patch(key) {
            it.copy(
                state = JobState.Queued, downloaded = 0, speed = null, eta = null, fraction = null,
                error = null, needsSignIn = false,
            )
        }
        onWork()
        running[key] = app.scope.launch {
            var again = false
            try {
                // Waits for a free slot; the job shows as "queued" until then.
                val saved = slots.withPermit { download(key, job.request) }
                patch(key) { it.copy(state = JobState.Done, file = saved) }
            } catch (e: CancellationException) {
                patch(key) { it.copy(state = JobState.Cancelled) }
            } catch (e: YtError.SignInRequired) {
                patch(key) {
                    it.copy(
                        state = JobState.Failed,
                        needsSignIn = true,
                        error = if (app.auth.signedIn.value) "YouTube did not accept the saved sign-in. Sign in again."
                        else "YouTube wants you to sign in for this video.",
                    )
                }
            } catch (e: Exception) {
                val message = when (e) {
                    is YtError -> e.message
                    is IOException -> "Could not save the file. Check the free storage space, then try again."
                    else -> null
                } ?: "Something went wrong. Try again."
                // YouTube changes often; a newer download engine may be the cure.
                again = e is YtError && find(key)?.retried == false && updated()
                patch(key) { it.copy(retried = true) }
                if (!again) patch(key) { it.copy(state = JobState.Failed, error = message) }
            } finally {
                withContext(NonCancellable) { app.storage.jobDir(key).deleteRecursively() }
            }
            if (again) {
                running.remove(key)
                run(key)
            }
        }
    }

    private suspend fun updated(): Boolean = try {
        app.engine.update(force = false)
    } catch (_: Exception) {
        false
    }

    private suspend fun download(key: String, request: Request): SavedFile {
        fun emit(p: Progress) = patch(key) {
            if (!it.active) it
            else it.copy(
                state = when (p.stage) {
                    Stage.Preparing -> JobState.Preparing
                    Stage.Downloading -> JobState.Downloading
                    Stage.Merging -> JobState.Merging
                    Stage.Converting -> JobState.Converting
                },
                downloaded = p.downloaded, speed = p.speed, eta = p.eta, fraction = p.fraction,
            )
        }

        if (!app.engine.ensure()) throw YtError.Other("Setting up did not finish. Check your internet connection.")

        // Analyse now if this video was not analysed yet (playlist items) or
        // the analysis is too old for its stream addresses to still work.
        val video = analyzer.known(request.id) ?: run {
            emit(Progress(Stage.Preparing))
            analyzer.video(request.url)
        }

        val settings = app.settings.value
        val plan = if (request.audioOnly) {
            Planner.audio(video.formats, settings.plan, request.editor)
                ?: throw YtError.Other("This video has no audio stream.")
        } else {
            Planner.video(video.formats, request.resolution, settings.plan, request.editor)
                ?: throw YtError.Other("This video has no downloadable video stream.")
        }
        patch(key) { it.copy(title = video.title, label = plan.label, detail = plan.detail, total = plan.total, fetch = plan.fetch) }

        var base = safeName(video.title)
        request.index?.let { base = String.format(java.util.Locale.US, "%02d - %s", it, base) }
        plan.resolution?.let { base = "$base [${it}p]" }

        val dir = app.storage.jobDir(key)
        dir.listFiles()?.forEach { it.deleteRecursively() }
        emit(Progress(Stage.Downloading, total = plan.fetch))
        // Short working names: the long title is only used for the finished file.
        var finished = app.engine.download(video.infoJson, plan.args, File(dir, "media"), plan.fetch, ::emit)

        val target = plan.convert
        if (target != null) {
            emit(Progress(Stage.Converting, fraction = 0.0))
            val converted = File(dir, "converted.${target.extension}")
            app.engine.convert(finished, converted, target, plan.copyAudio, video.duration) {
                emit(Progress(Stage.Converting, fraction = it))
            }
            finished.delete()
            finished = converted
        }

        emit(Progress(Stage.Merging, total = plan.total))
        val saved = app.storage.publish(finished, base, finished.extension.ifEmpty { plan.ext }, request.folder)
        if (!request.audioOnly && plan.resolution != null && settings.lastResolution != request.resolution) {
            app.settings.update { it.copy(lastResolution = request.resolution) }
        }
        return saved
    }

    companion object {
        /** How many downloads run at the same time; the rest wait in the queue. */
        const val PARALLEL = 2
    }
}
