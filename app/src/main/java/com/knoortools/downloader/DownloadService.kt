package com.knoortools.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Runs the download in a foreground service so it keeps going when the app is in the background. */
class DownloadService : Service() {

    companion object {
        const val ACTION_START = "com.knoortools.downloader.START"
        const val ACTION_CANCEL = "com.knoortools.downloader.CANCEL"
        const val EXTRA_URL = "url"
        const val EXTRA_MODE = "mode"
        private const val CHANNEL = "downloads"
        private const val NOTIF_RUNNING = 1
        private const val NOTIF_RESULT = 2
        private const val PROC_ID = "knoor-download"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var cancelled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                goForeground(getString(R.string.stage_engine), -1)
                if (job?.isActive == true) return START_NOT_STICKY
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val mode = intent.getStringExtra(EXTRA_MODE) ?: Modes.BEST
                cancelled = false
                job = scope.launch { download(url, mode) }
            }
            ACTION_CANCEL -> {
                cancelled = true
                runCatching { YoutubeDL.getInstance().destroyProcessById(PROC_ID) }
                if (job?.isActive != true) stopSelf()
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun download(url: String, mode: String) {
        val bus = DlBus.state
        val work = File(cacheDir, "dl")
        var result: Notification? = null
        try {
            bus.value = DlState.Running(-1f, -1, "", getString(R.string.stage_engine))
            Engine.await(applicationContext)
            work.deleteRecursively()
            work.mkdirs()

            val req = YoutubeDLRequest(url)
            for ((k, v) in Modes.options(mode)) {
                if (v == null) req.addOption(k) else req.addOption(k, v)
            }
            req.addOption("--no-playlist")
            req.addOption("--no-mtime")
            req.addOption("-o", work.absolutePath + "/%(title).80B [%(id)s].%(ext)s")

            val fetching = getString(R.string.stage_info)
            bus.value = DlState.Running(-1f, -1, "", fetching)
            var lastNotif = 0L
            YoutubeDL.getInstance().execute(req, PROC_ID) { progress: Float, eta: Long, line: String ->
                val stage = when {
                    line.contains("[Merger]") || line.contains("[ExtractAudio]") ||
                        line.contains("[VideoConvertor]") || line.contains("[FixupM") -> getString(R.string.stage_convert)
                    progress > 0f -> getString(R.string.stage_download)
                    else -> fetching
                }
                bus.value = DlState.Running(progress, eta, line, stage)
                val now = SystemClock.elapsedRealtime()
                if (now - lastNotif > 1000) {
                    lastNotif = now
                    val pct = if (progress > 0f) progress.toInt() else -1
                    updateNotif(if (pct >= 0) "$stage $pct%" else stage, pct)
                }
            }
            if (cancelled) throw InterruptedException("cancelled")

            val files = work.listFiles()?.filter {
                it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl")
            }.orEmpty()
            if (files.isEmpty()) error(getString(R.string.err_no_file))

            bus.value = DlState.Running(100f, 0, "", getString(R.string.stage_save))
            val saved = files.map { Saver.save(this, it) }
            bus.value = DlState.Done(saved)
            result = resultNotif(getString(R.string.notif_done), saved.first().name)
        } catch (e: Throwable) {
            if (cancelled) {
                bus.value = DlState.Cancelled
            } else {
                val msg = friendly(e)
                bus.value = DlState.Failed(msg)
                result = resultNotif(getString(R.string.notif_failed), msg)
            }
        } finally {
            work.deleteRecursively()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            result?.let { notifManager().notify(NOTIF_RESULT, it) }
            stopSelf()
        }
    }

    /** yt-dlp errors are long; keep the useful "ERROR:" lines. */
    private fun friendly(e: Throwable): String {
        val text = e.message ?: e.toString()
        val errLines = text.lines().filter { it.contains("ERROR", ignoreCase = false) }
        val picked = if (errLines.isNotEmpty()) errLines.joinToString("\n") else text
        return picked.trim().take(400)
    }

    // ---- notifications ----

    private fun notifManager() = getSystemService(NotificationManager::class.java)

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
            notifManager().createNotificationChannel(ch)
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun runningNotif(text: String, pct: Int): Notification {
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openAppIntent())
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .addAction(0, getString(R.string.cancel), cancel)
            .build()
    }

    private fun resultNotif(title: String, text: String): Notification {
        ensureChannel()
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
    }

    private fun goForeground(text: String, pct: Int) {
        ensureChannel()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIF_RUNNING, runningNotif(text, pct), type)
    }

    private fun updateNotif(text: String, pct: Int) {
        runCatching { notifManager().notify(NOTIF_RUNNING, runningNotif(text, pct)) }
    }

    override fun onDestroy() {
        if (job?.isActive == true) {
            cancelled = true
            runCatching { YoutubeDL.getInstance().destroyProcessById(PROC_ID) }
        }
        super.onDestroy()
    }
}
