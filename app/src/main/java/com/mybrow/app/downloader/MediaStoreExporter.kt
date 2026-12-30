package com.mybrow.app.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

data class DownloadCompletion(
    val contentUri: String,
    val finalBytes: Long
)

/**
 * Exports completed files using Android 11+ MediaStore Scoped Storage:
 * - Video files export to MediaStore.Video (`Movies/Mybrow/`) so they appear and play natively in Android/Samsung Gallery.
 * - Other files export to MediaStore.Downloads (`Downloads/Mybrow/`).
 * Falls back to FileProvider inside app external storage if MediaStore insert is unavailable.
 */
object MediaStoreExporter {

    fun exportToDownloads(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Uri? {
        if (!sourceFile.exists()) return null

        val cleanMime = mimeType.ifBlank { "application/octet-stream" }
        val isGalleryVideo = cleanMime.startsWith("video/", ignoreCase = true) ||
            displayName.endsWith(".mp4", ignoreCase = true) ||
            displayName.endsWith(".webm", ignoreCase = true) ||
            displayName.endsWith(".mkv", ignoreCase = true) ||
            displayName.endsWith(".mov", ignoreCase = true)

        val resolver = context.contentResolver
        val (collectionUri, values) = if (isGalleryVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, if (cleanMime.startsWith("video/")) cleanMime else "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Mybrow")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        } else {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI to ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, cleanMime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Mybrow")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }

        val itemUri = runCatching {
            resolver.insert(collectionUri, values)
        }.getOrNull()

        if (itemUri != null) {
            val copied = runCatching {
                resolver.openOutputStream(itemUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: error("Null output stream")
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
                true
            }.getOrDefault(false)

            if (copied) return itemUri
            runCatching { resolver.delete(itemUri, null, null) }
        }

        // Fallback to app external files Downloads directory via FileProvider
        return runCatching {
            val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Mybrow").apply { mkdirs() }
            val dest = File(fallbackDir, displayName)
            sourceFile.inputStream().use { inp ->
                dest.outputStream().use { out ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        }.getOrNull()
    }
}
