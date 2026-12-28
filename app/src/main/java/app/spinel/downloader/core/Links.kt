package app.spinel.downloader.core

import java.net.URI

sealed interface Link {
    data class Video(val id: String, val playlist: String?) : Link
    data class Playlist(val playlist: String) : Link

    /** A link, but not to a YouTube video or playlist. */
    data object Other : Link
}

object Links {
    private val videoId = Regex("^[\\w-]{11}$")
    private val pathId = Regex("^/(?:shorts|embed|live|v)/([\\w-]{11})")

    // Mixes ("RD…") and the personal lists are endless or private: not playlists to download.
    private val playlistId = Regex("^(PL|UU|FL|OL|LL)[\\w-]{10,}$")
    private val anyUrl = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

    /** Recognises the usual YouTube link shapes. `null` when the text is not a link at all. */
    fun parse(text: String): Link? {
        val t = text.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val uri = try {
            URI(if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t")
        } catch (_: Exception) {
            return null
        }
        val host = (uri.host ?: return null).lowercase().replace(Regex("^(www|m|music)\\."), "")
        val path = uri.path.orEmpty()
        val query = query(uri.rawQuery)
        fun ok(id: String?) = id?.takeIf { videoId.matches(it) }

        val list = query["list"]
        val playlist = list?.takeIf { playlistId.matches(it) }
        val id = when (host) {
            "youtu.be" -> ok(path.drop(1).substringBefore('/'))
            "youtube.com", "youtube-nocookie.com" ->
                if (path == "/watch") ok(query["v"]) else pathId.find(path)?.groupValues?.get(1)
            else -> return if (Regex("\\w\\.\\w").containsMatchIn(t)) Link.Other else null
        }
        return when {
            id != null -> Link.Video(id, playlist)
            playlist != null -> Link.Playlist(playlist)
            else -> Link.Other
        }
    }

    /**
     * The link inside a piece of shared text. Apps share links with words
     * around them ("Watch this: https://youtu.be/…"), so the first address
     * that leads to YouTube is taken; failing that, the text as it is.
     */
    fun extract(shared: String): String {
        val candidates = anyUrl.findAll(shared).map { it.value.trimEnd('.', ',', ')', ']', '!', '?', '"', '\'') }.toList()
        return candidates.firstOrNull { parse(it).let { l -> l != null && l != Link.Other } }
            ?: candidates.firstOrNull()
            ?: shared.trim()
    }

    private fun query(raw: String?): Map<String, String> =
        raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            val key = it.substringBefore('=')
            val value = it.substringAfter('=', "")
            decode(key) to decode(value)
        }

    private fun decode(s: String) = try {
        java.net.URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        s
    }

    fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"
    fun playlistUrl(id: String) = "https://www.youtube.com/playlist?list=$id"

    /** A small picture that every video has. */
    fun thumbnail(id: String) = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    /** A larger picture for the preview card; exists for every video. */
    fun thumbnailLarge(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
}
