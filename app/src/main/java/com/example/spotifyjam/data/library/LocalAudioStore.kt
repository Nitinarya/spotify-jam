package com.example.spotifyjam.data.library

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ImportedAudioFile(
    val trackId: String,
    val localPath: String,
    /** Title without extension (for UI). */
    val displayName: String,
    /** Original picker filename, e.g. file_example_MP3_700KB.mp3 — used for Drive upload name. */
    val sourceFileName: String,
    val durationMs: Long,
)

@Singleton
class LocalAudioStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun importFromUri(uri: Uri): ImportedAudioFile {
        val trackId = UUID.randomUUID().toString()
        val sourceFileName = queryDisplayName(uri)?.trim()?.takeIf { it.isNotEmpty() }
            ?: "uploaded_track.mp3"
        val displayName = sourceFileName.substringBeforeLast('.').ifBlank { sourceFileName }
        val extension = sourceFileName.substringAfterLast('.', "mp3").ifBlank { "mp3" }
        val dir = File(context.filesDir, "uploads").apply { mkdirs() }
        val outFile = File(dir, "$trackId.$extension")
        context.contentResolver.openInputStream(uri)?.use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Could not read selected audio file")

        val durationMs = readDurationMs(outFile) ?: readDurationMs(uri) ?: 0L
        return ImportedAudioFile(
            trackId = trackId,
            localPath = outFile.absolutePath,
            displayName = displayName,
            sourceFileName = sourceFileName,
            durationMs = durationMs,
        )
    }

    fun deleteLocalFile(path: String) {
        runCatching { File(path).takeIf { it.exists() }?.delete() }
    }

    private fun queryDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                return cursor.getString(index)
            }
        }
        return uri.lastPathSegment
    }

    private fun readDurationMs(source: Any): Long? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            when (source) {
                is File -> retriever.setDataSource(source.absolutePath)
                is Uri -> retriever.setDataSource(context, source)
                else -> return@runCatching null
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            retriever.release()
        }
    }.getOrNull()
}
