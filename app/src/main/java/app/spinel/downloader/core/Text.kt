package app.spinel.downloader.core

import java.util.Locale
import kotlin.math.roundToLong

private const val MB = 1024.0 * 1024.0
private const val GB = MB * 1024.0

/** "1.25 GB", "124 MB", "3.4 MB"; empty when the size is not known. */
fun formatSize(bytes: Long?): String = when {
    bytes == null -> ""
    bytes >= GB -> String.format(Locale.US, "%.2f GB", bytes / GB)
    bytes >= 10 * MB -> "${(bytes / MB).roundToLong()} MB"
    else -> String.format(Locale.US, "%.1f MB", bytes / MB)
}

/** "3:32", "1:02:05"; empty when the length is not known. */
fun formatClock(seconds: Double?): String {
    if (seconds == null || seconds.isNaN() || seconds.isInfinite()) return ""
    val s = maxOf(0L, seconds.roundToLong())
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%d:%02d", m, sec)
}

fun joinDots(vararg parts: String?): String = parts.filter { !it.isNullOrEmpty() }.joinToString(" · ")

/**
 * A title made safe as a file name on every file system a phone may use
 * (shared storage is often FAT-like and refuses the same characters Windows does).
 */
fun safeName(title: String): String {
    val cleaned = title.map { c ->
        when {
            c in "<>:\"/\\|?*" -> ' '
            c.isISOControl() -> ' '
            else -> c
        }
    }.joinToString("")
    val collapsed = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    // Android limits a file name to 255 bytes, not characters: titles in
    // scripts that take three bytes a letter must be cut shorter.
    var kept = collapsed.trim('.', ' ').take(150)
    while (kept.toByteArray(Charsets.UTF_8).size > 180) kept = kept.dropLast(1)
    if (kept.isNotEmpty() && kept.last().isHighSurrogate()) kept = kept.dropLast(1)
    return kept.trim('.', ' ').ifEmpty { "video" }
}
