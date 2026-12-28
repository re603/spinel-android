package app.spinel.downloader.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.spinel.downloader.Spinel
import app.spinel.downloader.core.AudioOffer
import app.spinel.downloader.core.Link
import app.spinel.downloader.core.Links
import app.spinel.downloader.core.Offer
import app.spinel.downloader.core.Offers
import app.spinel.downloader.core.YtError
import app.spinel.downloader.core.safeName
import app.spinel.downloader.engine.Analysed
import app.spinel.downloader.engine.DefaultResolution
import app.spinel.downloader.engine.Playlist
import app.spinel.downloader.engine.Request
import app.spinel.downloader.engine.SavedFile
import app.spinel.downloader.engine.Settings
import app.spinel.downloader.engine.Setup
import app.spinel.downloader.engine.Web
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Saving only a thumbnail: nothing yet, in progress, the saved file, or what went wrong. */
sealed interface ThumbState {
    data object Idle : ThumbState
    data object Saving : ThumbState
    data class Saved(val file: SavedFile) : ThumbState
    data class Failed(val message: String) : ThumbState
}

data class Preview(
    val url: String,
    val id: String,
    /** Playlist this video link belongs to, if any. */
    val playlist: String?,
    val title: String = "",
    val channel: String = "",
    val analysis: Analysed? = null,
    val error: String? = null,
    val needsSignIn: Boolean = false,
    val thumb: ThumbState = ThumbState.Idle,
)

data class PlaylistView(
    val url: String,
    val data: Playlist? = null,
    val picked: Set<String> = emptySet(),
    val error: String? = null,
    val needsSignIn: Boolean = false,
) {
    val pickedCount get() = data?.entries?.count { it.id in picked } ?: 0
}

/** Saving the thumbnails of a playlist's selected videos. */
sealed interface ListThumbs {
    data object Idle : ListThumbs
    data class Saving(val done: Int, val total: Int) : ListThumbs
    data class Saved(val saved: Int, val total: Int, val folder: String, val message: String) : ListThumbs
}

val PLAYLIST_QUALITIES = listOf(0, 2160, 1440, 1080, 720, 480, 360)

/** Everything the main screen shows and does. */
class MainModel(application: Application) : AndroidViewModel(application) {
    private val app = application as Spinel

    val settings = app.settings.flow
    val signedIn = app.auth.signedIn
    val account = app.auth.account
    val setup = app.engine.setup
    val jobs = app.queue.jobs

    var link by mutableStateOf("")
        private set
    var linkProblem by mutableStateOf<String?>(null)
        private set
    var preview by mutableStateOf<Preview?>(null)
        private set
    var list by mutableStateOf<PlaylistView?>(null)
        private set
    var resolution by mutableStateOf<Int?>(null)
    var listQuality by mutableStateOf(0)
    var listThumbs by mutableStateOf<ListThumbs>(ListThumbs.Idle)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    var editorHelp by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var showSignIn by mutableStateOf(false)

    /** Set when the user starts a download, so the screen can ask about notifications once. */
    var askNotifications by mutableStateOf(false)

    private var ready = false
    private val thumbCounter = AtomicInteger()

    init {
        app.auth.cleanUp()
        viewModelScope.launch { app.auth.loadAccount() }
        prepare()
    }

    /** The sign-in page has saved a session: close it and do again what was waiting for it. */
    fun signedInNow() {
        showSignIn = false
        preview?.takeIf { it.needsSignIn }?.let { p -> viewModelScope.launch { analyse(p.url) } }
        list?.takeIf { it.needsSignIn }?.let { l -> viewModelScope.launch { loadPlaylist(l.url) } }
        app.queue.retrySignIn()
    }

    fun update(change: (Settings) -> Settings) = app.settings.update(change)

    private fun patchPreview(url: String, change: (Preview) -> Preview) {
        preview?.takeIf { it.url == url }?.let { preview = change(it) }
    }

    private fun patchList(url: String, change: (PlaylistView) -> PlaylistView) {
        list?.takeIf { it.url == url }?.let { list = change(it) }
    }

    private fun flash(text: String) {
        note = text
        viewModelScope.launch {
            delay(6000)
            if (note == text) note = null
        }
    }

    /** Installs a newer download engine if there is one. True when it did. */
    private suspend fun refreshEngine(force: Boolean = false): Boolean = try {
        val updated = app.engine.update(force)
        if (updated) flash("Download engine updated")
        updated
    } catch (_: Exception) {
        false // offline, or the update could not be fetched: carry on with what is there
    }

    /** First-run set-up, then whatever was waiting for it. */
    fun prepare() {
        viewModelScope.launch {
            val firstRun = app.engine.versions().ytdlp == "built-in"
            if (!app.engine.ensure()) return@launch
            ready = true
            preview?.takeIf { it.analysis == null }?.let { launch { analyse(it.url) } }
            list?.takeIf { it.data == null }?.let { launch { loadPlaylist(it.url) } }
            if (!firstRun) refreshEngine(force = true)
        }
    }

    /** The app is in front again: a set-up that failed for want of a connection gets another go. */
    fun resumed() {
        if (setup.value is Setup.Failed) prepare()
    }

    // ------------------------------------------------------------ link field

    fun useLink(text: String) {
        link = text
        linkProblem = null
        val trimmed = text.trim()
        when (val parsed = Links.parse(trimmed)) {
            null, Link.Other -> {
                preview = null
                list = null
                if (parsed != null) linkProblem = "This does not look like a YouTube video or playlist link."
            }
            is Link.Playlist -> openPlaylist(parsed.playlist)
            is Link.Video -> {
                list = null
                if (preview?.url == trimmed) return
                preview = Preview(url = trimmed, id = parsed.id, playlist = parsed.playlist)
                resolution = null
                viewModelScope.launch {
                    Web.quickInfo(Links.watchUrl(parsed.id))?.let { q ->
                        patchPreview(trimmed) { if (it.analysis == null) it.copy(title = q.title, channel = q.channel) else it }
                    }
                }
                if (ready) viewModelScope.launch { analyse(trimmed) }
            }
        }
    }

    /** A link that arrived from another app's Share button. */
    fun useShared(text: String) = useLink(Links.extract(text))

    fun reset() {
        preview = null
        list = null
        link = ""
        linkProblem = null
    }

    // ------------------------------------------------------------ one video

    fun retryAnalysis() {
        preview?.let { viewModelScope.launch { analyse(it.url) } }
        list?.let { viewModelScope.launch { loadPlaylist(it.url) } }
    }

    private suspend fun analyse(url: String, again: Boolean = false) {
        patchPreview(url) { it.copy(error = null, needsSignIn = false) }
        try {
            val id = preview?.takeIf { it.url == url }?.id ?: return
            val analysis = app.analyzer.video(Links.watchUrl(id))
            if (preview?.url != url) return
            patchPreview(url) { it.copy(analysis = analysis, title = analysis.title, channel = analysis.channel) }
            val s = settings.value
            val available = Offers.video(analysis.formats, s.plan, false).map { it.resolution }
            val last = s.lastResolution
            resolution = if (s.defaultResolution == DefaultResolution.Last && last != null && last in available) last
            else available.firstOrNull()
        } catch (e: YtError.SignInRequired) {
            patchPreview(url) { it.copy(needsSignIn = true) }
        } catch (e: YtError.Other) {
            // YouTube changes often; a newer download engine may be the cure.
            if (!again && refreshEngine()) return analyse(url, true)
            patchPreview(url) { it.copy(error = e.message) }
        }
    }

    fun offers(s: Settings): List<Offer> =
        preview?.analysis?.let { Offers.video(it.formats, s.plan, s.editor) }.orEmpty()

    fun audioOffer(s: Settings): AudioOffer? =
        preview?.analysis?.let { Offers.audio(it.formats, s.plan, s.editor) }

    fun chosen(offers: List<Offer>): Offer? = offers.firstOrNull { it.resolution == resolution } ?: offers.firstOrNull()

    /** Saves only the picture, without the video. Works before the qualities are known. */
    fun saveThumbnail() {
        val p = preview ?: return
        when (val t = p.thumb) {
            ThumbState.Saving -> return
            is ThumbState.Saved -> {
                app.storage.open(t.file)
                return
            }
            else -> Unit
        }
        patchPreview(p.url) { it.copy(thumb = ThumbState.Saving) }
        viewModelScope.launch {
            val state = try {
                ThumbState.Saved(saveThumbnailFile(p.id, p.title, null))
            } catch (e: Exception) {
                ThumbState.Failed(e.message ?: "Could not save the thumbnail.")
            }
            patchPreview(p.url) { it.copy(thumb = state) }
        }
    }

    private suspend fun saveThumbnailFile(id: String, title: String, folder: String?): SavedFile {
        val bytes = Web.thumbnail(id)
        val dir = app.storage.jobDir("thumb-${thumbCounter.incrementAndGet()}")
        try {
            val file = File(dir, "thumbnail.jpg")
            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
            return app.storage.publish(file, safeName(title.ifBlank { id }), "jpg", folder)
        } finally {
            dir.deleteRecursively()
        }
    }

    fun startDownload() {
        val analysis = preview?.analysis ?: return
        val s = settings.value
        val request = Request(
            id = analysis.id,
            url = Links.watchUrl(analysis.id),
            resolution = null,
            editor = s.editor,
            audioOnly = s.audioOnly,
        )
        val job = if (s.audioOnly) {
            val audio = audioOffer(s) ?: return
            app.queue.newJob(request, analysis.title, "Audio", audio.detail, audio.size)
        } else {
            val c = chosen(offers(s)) ?: return
            app.queue.newJob(request.copy(resolution = c.resolution), analysis.title, "${c.resolution}p", c.detail, c.size)
        }
        enqueue(listOf(job))
    }

    private fun enqueue(jobs: List<app.spinel.downloader.engine.Job>) {
        app.queue.enqueue(jobs)
        if (!settings.value.askedForNotifications) askNotifications = true
        reset()
    }

    // ------------------------------------------------------------ playlists

    fun openPlaylist(id: String) {
        val url = Links.playlistUrl(id)
        preview = null
        if (list?.url == url) return
        list = PlaylistView(url)
        listThumbs = ListThumbs.Idle
        if (ready) viewModelScope.launch { loadPlaylist(url) }
    }

    private suspend fun loadPlaylist(url: String, again: Boolean = false) {
        patchList(url) { it.copy(error = null, needsSignIn = false) }
        try {
            val data = app.analyzer.playlist(url)
            patchList(url) { it.copy(data = data, picked = data.entries.map { e -> e.id }.toSet()) }
        } catch (e: YtError.SignInRequired) {
            patchList(url) { it.copy(needsSignIn = true) }
        } catch (e: YtError.Other) {
            if (!again && refreshEngine()) return loadPlaylist(url, true)
            patchList(url) { it.copy(error = e.message) }
        }
    }

    private fun picked(change: (PlaylistView) -> Set<String>) {
        list?.let { list = it.copy(picked = change(it)) }
        // A changed selection makes the link offer saving again.
        if (listThumbs !is ListThumbs.Saving) listThumbs = ListThumbs.Idle
    }

    fun togglePick(id: String) = picked { if (id in it.picked) it.picked - id else it.picked + id }

    fun pickAll(value: Boolean) = picked { l -> if (value) l.data?.entries?.map { it.id }.orEmpty().toSet() else emptySet() }

    /** Saves the thumbnails of the selected videos into the playlist's folder, a few at a time. */
    fun saveListThumbnails() {
        val l = list ?: return
        val data = l.data ?: return
        when (val now = listThumbs) {
            is ListThumbs.Saving -> return
            is ListThumbs.Saved -> if (now.saved > 0) {
                app.storage.showFolder(now.folder)
                return
            }
            else -> Unit
        }
        val todo = ArrayDeque(data.entries.filter { it.id in l.picked })
        if (todo.isEmpty()) return
        val folder = data.title
        val total = todo.size
        var done = 0
        var saved = 0
        var message = ""
        listThumbs = ListThumbs.Saving(0, total)
        viewModelScope.launch {
            // All on the main thread, so the counters need no locking.
            val workers = List(4) {
                launch {
                    while (true) {
                        val entry = todo.removeFirstOrNull() ?: break
                        try {
                            saveThumbnailFile(entry.id, entry.title, folder)
                            saved++
                        } catch (e: Exception) {
                            message = e.message.orEmpty()
                        }
                        listThumbs = ListThumbs.Saving(++done, total)
                    }
                }
            }
            workers.forEach { it.join() }
            listThumbs = ListThumbs.Saved(saved, total, folder, message)
        }
    }

    fun startPlaylist() {
        val l = list ?: return
        val data = l.data ?: return
        val s = settings.value
        val quality = listQuality
        val audio = s.audioOnly
        val jobs = data.entries.withIndex().filter { it.value.id in l.picked }.map { (i, e) ->
            app.queue.newJob(
                Request(
                    id = e.id,
                    url = Links.watchUrl(e.id),
                    resolution = if (audio || quality == 0) null else quality,
                    editor = s.editor,
                    audioOnly = audio,
                    folder = data.title,
                    index = i + 1,
                ),
                title = e.title,
                label = if (audio) "Audio" else if (quality != 0) "${quality}p" else "Best",
                detail = "",
                total = null,
            )
        }
        if (jobs.isNotEmpty()) enqueue(jobs)
    }

    // ------------------------------------------------------------ queue and the rest

    fun cancel(key: String) = app.queue.cancel(key)
    fun retry(key: String) = app.queue.run(key)
    fun remove(key: String) = app.queue.remove(key)
    fun retryFailed() = app.queue.retryFailed()
    fun clearFinished() = app.queue.clearFinished()

    fun play(file: SavedFile) {
        if (!app.storage.open(file)) flash("No app on this device can open this file")
    }

    fun share(file: SavedFile) {
        app.storage.share(file)
    }

    fun showFolder(folder: String? = null) {
        if (!app.storage.showFolder(folder)) flash("Open the Files app and look in ${app.storage.relativeDir(folder)}")
    }

    fun downloadFolder(): String = app.storage.relativeDir(null)

    fun signOut() = app.auth.signOut()

    /** Called by the sign-in page each time it has loaded a YouTube page. */
    suspend fun captureSignIn(): Boolean = app.auth.capture()

    fun versions() = app.engine.versions()

    /** For the settings page: looks for a newer engine; `null` when the check was not possible. */
    suspend fun checkForUpdates(): Boolean? = try {
        app.engine.update(force = true)
    } catch (_: Exception) {
        null
    }
}
