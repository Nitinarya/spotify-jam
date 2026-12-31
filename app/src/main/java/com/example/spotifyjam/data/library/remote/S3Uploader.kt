package com.example.spotifyjam.data.library.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

data class CloudUploadResult(
    /** Google Drive file id (stored as objectKey / storagePath). */
    val fileId: String,
)

/**
 * PUTs audio bytes to a cloud resumable upload URL.
 * Used with Google Drive resumable sessions (same PUT pattern as the old S3 flow).
 */
@Singleton
class S3Uploader @Inject constructor(
    @Named("s3UploadClient") private val client: OkHttpClient,
) {
    suspend fun upload(file: File, uploadUrl: String, contentType: String): CloudUploadResult {
        return withContext(Dispatchers.IO) {
            val body = file.asRequestBody(contentType.toMediaType())
            val request = Request.Builder()
                .url(uploadUrl)
                .put(body)
                .header("Content-Type", contentType)
                .build()
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Drive upload failed (${response.code}): ${responseBody.take(200)}")
                }
                val fileId = parseDriveFileId(responseBody)
                    ?: error("Drive upload succeeded but response had no file id: ${responseBody.take(200)}")
                CloudUploadResult(fileId = fileId)
            }
        }
    }

    private fun parseDriveFileId(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            JSONObject(body).optString("id").takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
