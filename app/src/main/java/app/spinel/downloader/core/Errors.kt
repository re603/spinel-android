package app.spinel.downloader.core

/** Why a yt-dlp run did not succeed. */
sealed class YtError(message: String) : Exception(message) {
    /** YouTube wants a signed-in session (bot check, age limit, private, members-only). */
    class SignInRequired : YtError("YouTube wants you to sign in for this video.")

    /** The user cancelled the download. */
    class Cancelled : YtError("Cancelled")

    class Other(message: String) : YtError(message)
}

object Errors {
    private val signIn = listOf(
        "sign in to confirm",
        "sign in to view",
        "login_required",
        "private video",
        "members-only",
        "join this channel",
        "use --cookies",
    )

    const val NO_REASON = "The download engine stopped without saying why. Try again."

    const val NO_STREAMS = "YouTube did not list this video's qualities. Try again in a moment."

    /**
     * True when yt-dlp found no stream it could use. While a video is only
     * being looked up nothing has been chosen yet, so this means its streams
     * could not be read at all, not that one quality has gone.
     */
    fun noStreams(stderr: String): Boolean = "requested format is not available" in stderr.lowercase()

    /** Reads yt-dlp's error output and says what kind of failure it was. */
    fun classify(stderr: String): YtError {
        val lower = stderr.lowercase()
        if (signIn.any { it in lower }) return YtError.SignInRequired()
        val message = stderr.lines().lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
        return YtError.Other(if (message.isNullOrEmpty()) NO_REASON else plain(message))
    }

    /**
     * Turns yt-dlp's wording into a plain sentence with one suggested action.
     * Messages that are not recognised are passed on, without yt-dlp's prefixes.
     */
    fun plain(message: String): String {
        val lower = message.lowercase()
        fun has(vararg needles: String) = needles.any { it in lower }
        return when {
            has("drm") -> "This video is copy-protected and cannot be downloaded."
            has("not available in your country", "blocked it in your country", "geo-restricted", "geo restricted") ->
                "This video is not available in your country."
            has("live event will begin", "premieres in", "premiere will begin") ->
                "This video has not been shown yet. Try again once it is out."
            has("playlist does not exist", "playlist is private") ->
                "This playlist does not exist or is private."
            has(
                "video unavailable", "video is unavailable", "video is not available", "has been removed",
                "has been terminated", "no longer available", "does not exist",
            ) -> "This video is not available on YouTube. It may have been removed or made private."
            has("http error 429", "too many requests") ->
                "YouTube is limiting requests from this connection. Wait a few minutes, then try again."
            has("http error 403") ->
                "YouTube refused the download. Try again; if it keeps failing, sign out and sign in again."
            has("no space left", "errno 28", "not enough space") ->
                "The storage is full. Free some space, then try again."
            has("permission denied", "errno 13", "access is denied", "operation not permitted") ->
                "Could not save the file to the download folder. Try again."
            has("requested format is not available") ->
                "YouTube no longer offers this quality for the video. Paste the link again to see what is available."
            has("unsupported url", "incomplete youtube id", "is not a valid url", "truncated") ->
                "This link does not lead to a YouTube video. Copy the link again from YouTube."
            has(
                "getaddrinfo", "timed out", "unable to download webpage", "unable to download api page",
                "connection reset", "connection aborted", "network is unreachable", "name resolution",
                "no address associated", "failed to resolve", "ssl", "errno 7", "errno 101",
            ) -> "Could not reach YouTube. Check your internet connection, then try again."
            else -> {
                // "[youtube] dQw4w9WgXcQ: Something happened" -> "Something happened"
                val rest = if (message.startsWith("[")) {
                    val after = message.substringAfter("] ", "")
                    if ("] " in message) after else message
                } else message
                val id = rest.substringBefore(": ", "")
                if (": " in rest && id.length == 11 && ' ' !in id) rest.substringAfter(": ") else rest
            }
        }
    }
}
