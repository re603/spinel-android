package app.spinel.downloader.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** What a finished helper program left behind. */
class Output(val code: Int, val stdout: String, val stderr: String)

/**
 * Runs the helper programs (yt-dlp, ffmpeg) and makes sure that stopping one
 * also stops everything it started: yt-dlp runs ffmpeg and a script runtime
 * as its own child processes, and those would otherwise keep going.
 */
object Runner {
    /**
     * Runs [command] to its end. With [onLine], every line of both output
     * streams is handed over as it appears (and not collected). Cancelling
     * the calling coroutine ends the program and its children.
     */
    suspend fun run(
        command: List<String>,
        environment: Map<String, String>,
        directory: File,
        onLine: ((String) -> Unit)? = null,
    ): Output = withContext(Dispatchers.IO) {
        val process = ProcessBuilder(command).directory(directory).apply { environment().putAll(environment) }.start()
        runCatching { process.outputStream.close() }
        val lock = Any()
        fun read(stream: InputStream): String = stream.bufferedReader().use { reader ->
            if (onLine == null) reader.readText()
            else buildString {
                reader.forEachLine { line ->
                    synchronized(lock) { onLine(line) }
                    // Kept short: only the tail matters when something goes wrong.
                    if (length < 64_000) appendLine(line)
                }
            }
        }
        try {
            coroutineScope {
                val out = async { runCatching { read(process.inputStream) }.getOrDefault("") }
                val err = async { runCatching { read(process.errorStream) }.getOrDefault("") }
                val code = try {
                    runInterruptible { process.waitFor() }
                } catch (e: CancellationException) {
                    // Ends the readers too: their streams close with the process.
                    killTree(process)
                    throw e
                }
                Output(code, out.await(), err.await())
            }
        } finally {
            if (process.isAlive) killTree(process)
        }
    }

    private val pidPattern = Regex("pid=(\\d+)")

    private fun pidOf(process: Process): Int? =
        pidPattern.find(process.toString())?.groupValues?.get(1)?.toIntOrNull()

    /** Ends a process and every process below it, children first. */
    fun killTree(process: Process) {
        val root = pidOf(process)
        if (root != null) {
            val children = HashMap<Int, MutableList<Int>>()
            File("/proc").listFiles()?.forEach { dir ->
                val pid = dir.name.toIntOrNull() ?: return@forEach
                val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: return@forEach
                // "pid (name) state parent …": the name may itself contain brackets and spaces.
                val parent = stat.substringAfterLast(')').trim().split(' ').getOrNull(1)?.toIntOrNull()
                    ?: return@forEach
                children.getOrPut(parent) { mutableListOf() }.add(pid)
            }
            val found = mutableListOf<Int>()
            val queue = ArrayDeque(listOf(root))
            while (queue.isNotEmpty()) {
                val pid = queue.removeFirst()
                found += pid
                children[pid]?.let(queue::addAll)
            }
            found.asReversed().forEach { runCatching { android.os.Process.killProcess(it) } }
        }
        runCatching { process.destroyForcibly() }
    }
}
