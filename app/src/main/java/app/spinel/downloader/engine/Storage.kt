package app.spinel.downloader.engine

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import app.spinel.downloader.core.safeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/** A finished file in the device's shared Download folder. */
data class SavedFile(
    /** Address other apps can open it with. */
    val uri: Uri,
    /** "Download/Spinel/Name [1080p].mp4", for display. */
    val displayPath: String,
    val name: String,
    val size: Long,
    val mime: String,
)

/**
 * Where files live. Downloads are made in the app's own working folder and
 * moved, once complete, into "Download/Spinel" on shared storage, where the
 * gallery, the Files app and other apps find them. No storage permission is
 * needed for that on Android 10 and later.
 */
class Storage(private val context: Context) {
    /** Unfinished downloads; emptied at every start. */
    val workDir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "work")

    fun jobDir(key: String): File = File(workDir, key).apply { mkdirs() }

    fun clearWork() {
        workDir.deleteRecursively()
        workDir.mkdirs()
    }

    /** "Download/Spinel" or "Download/Spinel/<playlist>". */
    fun relativeDir(folder: String?): String =
        listOfNotNull(Environment.DIRECTORY_DOWNLOADS, FOLDER, folder?.let(::safeName)).joinToString("/")

    /**
     * Moves a finished file into the shared folder under [base].[ext]; when
     * that name is taken, " (2)", " (3)"… is added. Returns where it ended up.
     */
    suspend fun publish(source: File, base: String, ext: String, folder: String?): SavedFile =
        withContext(Dispatchers.IO) {
            val mime = mimeOf(ext)
            val size = source.length()
            val relative = relativeDir(folder)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                moveDirectly(source, relative, base, ext)?.let { target ->
                    val uri = scan(target, mime) ?: Uri.fromFile(target)
                    return@withContext SavedFile(uri, "$relative/${target.name}", target.name, size, mime)
                }
            }
            copyThroughMediaStore(source, relative, base, ext, mime, size)
        }

    /** Android 11 and later let an app create files in Download by path: a move costs nothing. */
    private fun moveDirectly(source: File, relative: String, base: String, ext: String): File? {
        return try {
            val dir = File(Environment.getExternalStorageDirectory(), relative)
            if (!dir.isDirectory && !dir.mkdirs()) return null
            var n = 1
            while (n < 500) {
                val name = if (n == 1) "$base.$ext" else "$base ($n).$ext"
                val target = File(dir, name)
                // createNewFile also refuses names taken by files this app cannot see.
                val created = try {
                    target.createNewFile()
                } catch (_: IOException) {
                    false
                }
                if (created) {
                    if (source.renameTo(target)) return target
                    return try {
                        source.copyTo(target, overwrite = true)
                        source.delete()
                        target
                    } catch (_: IOException) {
                        target.delete()
                        null
                    }
                }
                if (!target.exists() && n > 3) return null
                n++
            }
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private suspend fun scan(file: File, mime: String): Uri? = suspendCancellableCoroutine { continuation ->
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(mime)) { _, uri ->
            if (continuation.isActive) continuation.resume(uri)
        }
    }

    private fun copyThroughMediaStore(
        source: File,
        relative: String,
        base: String,
        ext: String,
        mime: String,
        size: Long,
    ): SavedFile {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$base.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("Could not save the file to the download folder.")
        try {
            resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out, 1 shl 20) } }
                ?: throw IOException("Could not save the file to the download folder.")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        source.delete()
        // The system may have changed the name to keep it unique.
        val name = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "$base.$ext"
        return SavedFile(uri, "$relative/$name", name, size, mime)
    }

    /** Opens a finished file in whatever app plays it. False when no app can. */
    fun open(file: SavedFile): Boolean = start(
        Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    fun share(file: SavedFile): Boolean {
        val send = Intent(Intent.ACTION_SEND)
            .setType(file.mime)
            .putExtra(Intent.EXTRA_STREAM, file.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return start(Intent.createChooser(send, null))
    }

    /** Shows the download folder in the device's Files app. */
    fun showFolder(folder: String? = null): Boolean {
        val path = relativeDir(folder)
        val document = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")
        val inFiles = Intent(Intent.ACTION_VIEW).setDataAndType(document, DocumentsContract.Document.MIME_TYPE_DIR)
        return start(inFiles) || start(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        const val FOLDER = "Spinel"

        fun mimeOf(ext: String): String = when (ext.lowercase()) {
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "m4a" -> "audio/mp4"
            "opus" -> "audio/ogg"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/x-wav"
            "jpg", "jpeg" -> "image/jpeg"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) ?: "application/octet-stream"
        }
    }
}
