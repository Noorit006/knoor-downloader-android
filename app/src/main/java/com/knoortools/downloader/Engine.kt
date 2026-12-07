package com.knoortools.downloader

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** yt-dlp + ffmpeg engine. First start unpacks Python (~10-30 s), later starts are fast. */
object Engine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var init: Deferred<Unit>? = null
    private const val PREFS = "engine"
    private const val KEY_LAST_UPDATE = "last_update"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    @Synchronized
    fun start(ctx: Context): Deferred<Unit> {
        init?.let { return it }
        val app = ctx.applicationContext
        val d = scope.async {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
            } catch (e: Throwable) {
                synchronized(this@Engine) { init = null } // allow a retry next time
                throw e
            }
        }
        init = d
        return d
    }

    suspend fun await(ctx: Context) = start(ctx).await()

    fun version(ctx: Context): String? =
        runCatching { YoutubeDL.getInstance().version(ctx.applicationContext) }.getOrNull()

    /** Updates yt-dlp itself. Sites change often, so this keeps downloads working. */
    suspend fun update(ctx: Context): String = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        await(app)
        val status = YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply()
        status?.name ?: "UNKNOWN"
    }

    /** Silent update at most once a day. */
    fun autoUpdate(ctx: Context) {
        val app = ctx.applicationContext
        val last = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_UPDATE, 0)
        if (System.currentTimeMillis() - last < DAY_MS) return
        scope.launch {
            if (DlBus.state.value is DlState.Running) return@launch
            runCatching { update(app) }
        }
    }
}
