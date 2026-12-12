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
 * Exports completed files to `Downloads/Mybrow/` using Android 11+ MediaStore Scoped Storage,
 * with FileProvider fallback inside app external Downloads if MediaStore insert is unavailable.
 */
object MediaStoreExporter {

    fun exportToDownloads(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Uri? {
        if (!sourceFile.exists()) return null

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Mybrow")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val itemUri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()

        if (itemUri != null) {
            val copied = runCatching {
                resolver.openOutputStream(itemUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: error("Null output stream")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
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
