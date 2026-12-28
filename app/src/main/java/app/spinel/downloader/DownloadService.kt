package app.spinel.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.spinel.downloader.core.formatSize
import app.spinel.downloader.core.joinDots
import app.spinel.downloader.engine.Job
import app.spinel.downloader.engine.JobState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Keeps downloads running while the app is not on screen, and shows their
 * progress as a notification. It runs only while something is in the queue.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var seenDone = 0
    private var seenFailed = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as Spinel
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW)
                .apply { description = getString(R.string.channel_downloads_description) },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_FINISHED, getString(R.string.channel_finished), NotificationManager.IMPORTANCE_DEFAULT),
        )
        // The screen may switch off; the download must not stop with it.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "spinel:downloads")
            .apply { acquire(12 * 60 * 60 * 1000L) }

        val before = app.queue.jobs.value
        seenDone = before.count { it.state == JobState.Done }
        seenFailed = before.count { it.state == JobState.Failed }
        scope.launch {
            app.queue.jobs.collect { jobs ->
                val active = jobs.filter { it.active }
                if (active.isEmpty()) {
                    finish(jobs)
                    return@collect
                }
                manager.notify(ID_PROGRESS, progress(active))
                // At most two updates a second: the system drops faster ones anyway.
                delay(500)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as Spinel
        val active = app.queue.jobs.value.filter { it.active }
        ServiceCompat.startForeground(this, ID_PROGRESS, progress(active), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (active.isEmpty()) finish(app.queue.jobs.value)
        return START_NOT_STICKY
    }

    /** Android limits how long this kind of service may run in a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun base(channel: String) = NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(ContextCompat.getColor(this, R.color.accent))
        .setContentIntent(openApp())

    private fun progress(active: List<Job>): Notification {
        val builder = base(CHANNEL_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (active.isEmpty()) return builder.setContentTitle("Downloading…").setProgress(0, 0, true).build()

        val one = active.singleOrNull()
        val converting = active.firstOrNull { it.state == JobState.Converting }
        val running = active.filter { it.state == JobState.Downloading }
        val known = running.isNotEmpty() && running.all { (it.fetch ?: it.total) != null }
        val fraction = when {
            one?.state == JobState.Converting -> one.fraction
            known -> running.sumOf { it.downloaded }.toDouble() / running.sumOf { it.fetch ?: it.total ?: 0 }.coerceAtLeast(1)
            else -> null
        }
        val percent = fraction?.let { (it * 100).roundToInt().coerceIn(0, 100) }
        val speed = running.mapNotNull { it.speed }.sum().takeIf { it > 0 }?.let { "${formatSize(it.toLong())}/s" }
        val text = when {
            one?.state == JobState.Converting -> joinDots("Converting for editors", percent?.let { "$it%" })
            one?.state == JobState.Merging -> "Finishing…"
            running.isEmpty() && converting != null -> "Converting for editors"
            running.isEmpty() -> "Getting ready…"
            else -> joinDots(percent?.let { "$it%" }, speed)
        }
        return builder
            .setContentTitle(one?.title?.ifBlank { null } ?: "Downloading ${active.size} files")
            .setContentText(text)
            .setProgress(100, percent ?: 0, percent == null)
            .build()
    }

    /** Nothing left to do: say so if nobody is looking, then stop. */
    private fun finish(jobs: List<Job>) {
        val app = application as Spinel
        val done = jobs.count { it.state == JobState.Done } - seenDone
        val failed = jobs.count { it.state == JobState.Failed } - seenFailed
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (!app.visible && (done > 0 || failed > 0)) {
            val title = when {
                failed == 0 -> if (done == 1) "Download finished" else "$done downloads finished"
                done == 0 -> if (failed == 1) "A download failed" else "$failed downloads failed"
                else -> "$done finished, $failed failed"
            }
            val last = jobs.firstOrNull { it.state == JobState.Done || it.state == JobState.Failed }
            val notification = base(CHANNEL_FINISHED)
                .setContentTitle(title)
                .setContentText(if (done + failed == 1) last?.title else "Open Spinel to see them")
                .setAutoCancel(true)
                .build()
            runCatching { getSystemService(NotificationManager::class.java).notify(ID_FINISHED, notification) }
        }
        stopSelf()
    }

    companion object {
        private const val CHANNEL_PROGRESS = "downloads"
        private const val CHANNEL_FINISHED = "finished"
        private const val ID_PROGRESS = 1
        private const val ID_FINISHED = 2

        fun start(context: Context) {
            // Refused when the app is in the background and nothing is running
            // yet; the download then simply runs for as long as the app lives.
            runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
        }
    }
}
