package com.knoortools.downloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File

/** Moves a finished file from app cache into the phone's Download/K.Noor Downloader folder. */
object Saver {
    const val FOLDER = "K.Noor Downloader"

    private fun mime(f: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
            ?: "application/octet-stream"

    fun save(ctx: Context, f: File): SavedFile {
        val mime = mime(f)
        return if (Build.VERSION.SDK_INT >= 29) {
            val r = ctx.contentResolver
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: error("Could not create the file in Downloads")
            try {
                r.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
                cv.clear()
                cv.put(MediaStore.Downloads.IS_PENDING, 0)
                r.update(uri, cv, null, null)
            } catch (e: Throwable) {
                r.delete(uri, null, null)
                throw e
            }
            SavedFile(f.name, uri, mime)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
            dir.mkdirs()
            var dest = File(dir, f.name)
            var i = 1
            while (dest.exists()) {
                dest = File(dir, "${f.nameWithoutExtension} ($i).${f.extension}")
                i++
            }
            f.copyTo(dest)
            MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime), null)
            SavedFile(dest.name, null, mime)
        }
    }
}
