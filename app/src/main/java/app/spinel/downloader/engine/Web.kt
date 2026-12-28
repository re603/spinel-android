package app.spinel.downloader.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.spinel.downloader.core.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

class QuickInfo(val title: String, val channel: String)

/** The few plain web requests the app makes itself. */
object Web {
    private const val AGENT = "spinel-android"

    private fun connect(address: String, timeout: Int): HttpURLConnection =
        (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeout
            readTimeout = timeout
            setRequestProperty("User-Agent", AGENT)
        }

    /** The bytes at [address]; `null` when the server says there is nothing there. */
    @Throws(IOException::class)
    private fun fetch(address: String, timeout: Int = 15_000): ByteArray? {
        val connection = connect(address, timeout)
        try {
            val code = connection.responseCode
            if (code == 200) return connection.inputStream.use { it.readBytes() }
            if (code in 400..499) return null
            throw IOException("The server answered $code")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Title and channel from YouTube's oEmbed service: answers in a fraction
     * of a second, so the preview can appear while the full analysis is running.
     */
    suspend fun quickInfo(url: String): QuickInfo? = withContext(Dispatchers.IO) {
        try {
            val address = "https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(url, "UTF-8")
            val json = fetch(address, 8_000)?.let { Json.parseToJsonElement(it.decodeToString()) as? JsonObject }
            json?.let { QuickInfo(it.string("title").orEmpty(), it.string("author_name").orEmpty()) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * A video's thumbnail picture as a JPG, the largest size YouTube has.
     * Throws [IOException] with a sentence for the user when there is none
     * or YouTube cannot be reached.
     */
    suspend fun thumbnail(id: String): ByteArray = withContext(Dispatchers.IO) {
        for (size in listOf("maxresdefault", "sddefault", "hqdefault")) {
            val bytes = try {
                fetch("https://i.ytimg.com/vi/$id/$size.jpg", 20_000)
            } catch (_: IOException) {
                throw IOException("Could not reach YouTube. Check your internet connection, then try again.")
            }
            // A size that does not exist answers "not found": try the next one.
            if (bytes != null && bytes.isNotEmpty()) return@withContext bytes
        }
        throw IOException("This video has no thumbnail to save.")
    }

    // ------------------------------------------------------------ pictures

    private val memory = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun cached(address: String): ImageBitmap? = memory.get(address)

    /** A picture for the interface, kept in memory and on disk; `null` when it cannot be had. */
    suspend fun picture(context: Context, address: String): ImageBitmap? {
        memory.get(address)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val dir = File(context.cacheDir, "pictures").apply { mkdirs() }
                val name = MessageDigest.getInstance("SHA-1").digest(address.toByteArray())
                    .joinToString("") { "%02x".format(it) }
                val file = File(dir, name)
                val bytes = if (file.exists()) file.readBytes() else fetch(address)?.also { file.writeBytes(it) }
                val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
                if (bitmap == null) file.delete() else memory.put(address, bitmap)
                bitmap
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Keeps the picture cache from growing without end. */
    fun trimPictures(context: Context, maxBytes: Long = 30L * 1024 * 1024) {
        val files = File(context.cacheDir, "pictures").listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > maxBytes) file.delete()
        }
    }
}
