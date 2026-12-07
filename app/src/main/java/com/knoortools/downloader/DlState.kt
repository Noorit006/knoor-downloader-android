package com.knoortools.downloader

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

data class SavedFile(val name: String, val uri: Uri?, val mime: String)

sealed interface DlState {
    data object Idle : DlState
    /** percent < 0 means "unknown yet". */
    data class Running(val percent: Float, val etaSec: Long, val line: String, val stage: String) : DlState
    data class Done(val files: List<SavedFile>) : DlState
    data class Failed(val message: String) : DlState
    data object Cancelled : DlState
}

object DlBus {
    val state = MutableStateFlow<DlState>(DlState.Idle)
}

/** Same quality choices as the Windows version. */
object Modes {
    const val BEST = "best"
    const val MP3 = "mp3"

    fun options(mode: String): List<Pair<String, String?>> = when (mode) {
        MP3 -> listOf("-x" to null, "--audio-format" to "mp3", "--audio-quality" to "0")
        else -> {
            val sort = if (mode == BEST) "ext:mp4:m4a" else "res:$mode,ext:mp4:m4a"
            listOf("-f" to "bv*+ba/b", "-S" to sort, "--merge-output-format" to "mp4")
        }
    }
}
