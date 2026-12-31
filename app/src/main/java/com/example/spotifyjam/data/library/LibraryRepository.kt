package com.example.spotifyjam.data.library

import android.net.Uri
import com.example.spotifyjam.data.auth.AuthRepository
import com.example.spotifyjam.data.library.local.LocalTrackDao
import com.example.spotifyjam.data.library.local.LocalTrackEntity
import com.example.spotifyjam.data.library.remote.LibraryApi
import com.example.spotifyjam.data.library.remote.PresignRequest
import com.example.spotifyjam.data.library.remote.S3Uploader
import com.example.spotifyjam.data.library.remote.SaveTrackRequest
import com.example.spotifyjam.domain.model.LibraryTrack
import com.example.spotifyjam.domain.model.SyncStatus
import com.example.spotifyjam.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeout
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first personal library.
 * Local: Room + filesDir.
 * Cloud: Google Drive (audio) + Aiven Postgres via library API (metadata only).
 * Jam sync stays on Firebase RTDB.
 */
@Singleton
class LibraryRepository @Inject constructor(
    private val dao: LocalTrackDao,
    private val audioStore: LocalAudioStore,
    private val authRepository: AuthRepository,
    private val libraryApi: LibraryApi,
    private val s3Uploader: S3Uploader,
) {
    fun observeLibrary(): Flow<List<LibraryTrack>> {
        val uid = authRepository.currentUser?.uid.orEmpty()
        return dao.observeForUser(uid).map { list -> list.map { it.toLibraryTrack() } }
    }

    suspend fun importTrack(
        uri: Uri,
        title: String? = null,
        artist: String? = null,
    ): Result<LibraryTrack> = runCatching {
        val user = authRepository.currentUser ?: error("Not signed in")
        val imported = audioStore.importFromUri(uri)
        val entity = LocalTrackEntity(
            id = imported.trackId,
            ownerUid = user.uid,
            trackName = title?.trim()?.takeIf { it.isNotEmpty() } ?: imported.displayName,
            artistName = artist?.trim()?.takeIf { it.isNotEmpty() } ?: "Me",
            localPath = imported.localPath,
            sourceFileName = imported.sourceFileName,
            durationMs = imported.durationMs,
            syncStatus = SyncStatus.PENDING.name,
        )
        dao.upsert(entity)
        entity.toLibraryTrack()
    }

    suspend fun syncPendingUploads(): Result<Int> {
        return try {
            authRepository.currentUser
                ?: error("Not signed in — open the app and continue as guest first")
            val uid = authRepository.currentUser!!.uid
            val pending = dao.getPendingForUser(uid)
            var synced = 0
            pending.forEach { track ->
                try {
                    uploadOne(track)
                    synced++
                } catch (e: CancellationException) {
                    dao.updateSync(
                        id = track.id,
                        status = SyncStatus.PENDING.name,
                        remoteUrl = track.remoteUrl,
                        storagePath = track.storagePath,
                        thumbnailUrl = track.thumbnailUrl,
                        lastError = "",
                    )
                    throw e
                } catch (e: Exception) {
                    dao.updateSync(
                        id = track.id,
                        status = SyncStatus.FAILED.name,
                        remoteUrl = track.remoteUrl,
                        storagePath = track.storagePath,
                        thumbnailUrl = track.thumbnailUrl,
                        lastError = friendlyError(e),
                    )
                }
            }
            Result.success(synced)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun uploadOne(track: LocalTrackEntity) {
        dao.updateSync(
            id = track.id,
            status = SyncStatus.SYNCING.name,
            remoteUrl = track.remoteUrl,
            storagePath = track.storagePath,
            thumbnailUrl = track.thumbnailUrl,
            lastError = "",
        )
        val file = File(track.localPath)
        require(file.exists()) { "Local file missing on this phone" }
        require(file.length() > 0L) { "Local file is empty" }

        val driveFileName = track.sourceFileName.takeIf { it.isNotBlank() }
            ?: run {
                val ext = file.name.substringAfterLast('.', "mp3")
                "${track.trackName}.$ext"
            }
        val contentType = guessContentType(driveFileName)
        val presign = withTimeout(URL_TIMEOUT_MS) {
            libraryApi.presign(
                PresignRequest(
                    trackId = track.id,
                    fileName = driveFileName,
                    contentType = contentType,
                ),
            )
        }

        val uploaded = withTimeout(UPLOAD_TIMEOUT_MS) {
            s3Uploader.upload(
                file = file,
                uploadUrl = presign.uploadUrl,
                contentType = presign.contentType ?: contentType,
            )
        }

        val saved = withTimeout(URL_TIMEOUT_MS) {
            libraryApi.saveTrack(
                SaveTrackRequest(
                    id = track.id,
                    trackName = track.trackName,
                    artistName = track.artistName,
                    durationMs = track.durationMs,
                    objectKey = uploaded.fileId,
                    thumbnailUrl = track.thumbnailUrl,
                ),
            ).track
        }

        dao.updateSync(
            id = track.id,
            status = SyncStatus.SYNCED.name,
            remoteUrl = saved.remoteUrl,
            storagePath = saved.objectKey ?: uploaded.fileId,
            thumbnailUrl = saved.thumbnailUrl.orEmpty(),
            lastError = "",
        )
    }

    /**
     * Search audio files in the shared Google Drive jam folder by name.
     * Results already include HTTPS stream URLs safe to put in a Firebase jam.
     */
    suspend fun searchDrive(query: String): Result<List<Track>> = runCatching {
        val q = query.trim()
        if (q.isEmpty()) return@runCatching emptyList()
        withTimeout(URL_TIMEOUT_MS) {
            libraryApi.searchDrive(q).tracks.map { it.toJamTrack() }
        }
    }

    suspend fun deleteTrack(trackId: String) {
        val existing = dao.getById(trackId) ?: return
        dao.delete(trackId)
        audioStore.deleteLocalFile(existing.localPath)
        if (existing.syncStatus == SyncStatus.SYNCED.name || existing.storagePath.isNotBlank()) {
            runCatching { libraryApi.deleteTrack(trackId) }
        }
    }

    private fun guessContentType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            else -> "audio/mpeg"
        }
    }

    private fun friendlyError(e: Exception): String {
        val raw = generateSequence(e as Throwable) { it.cause }
            .mapNotNull { it.message }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        return when {
            raw.contains("Failed to connect", ignoreCase = true) ||
                raw.contains("Unable to resolve host", ignoreCase = true) ||
                raw.contains("Connection refused", ignoreCase = true) ->
                "Library API unreachable. Start backend and set library.api.base.url in local.properties."
            raw.contains("401", ignoreCase = true) ||
                raw.contains("Unauthorized", ignoreCase = true) ->
                "Auth failed talking to library API. Check Firebase service account on backend."
            raw.contains("Timeout", ignoreCase = true) ||
                e is kotlinx.coroutines.TimeoutCancellationException ->
                "Upload timed out. Check network / Google Drive and try Sync again."
            else -> raw.ifBlank { e.javaClass.simpleName }
        }
    }

    companion object {
        private const val UPLOAD_TIMEOUT_MS = 120_000L
        private const val URL_TIMEOUT_MS = 30_000L
    }
}
