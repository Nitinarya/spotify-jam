package com.example.spotifyjam.data.library.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.spotifyjam.domain.model.LibraryTrack
import com.example.spotifyjam.domain.model.SyncStatus
import com.example.spotifyjam.domain.model.Track

@Entity(tableName = "local_tracks")
data class LocalTrackEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val trackName: String,
    val artistName: String,
    val localPath: String,
    /** Original filename from device (e.g. song.mp3) for cloud upload naming. */
    val sourceFileName: String = "",
    val remoteUrl: String = "",
    /** Google Drive file id (not Firebase path). */
    val storagePath: String = "",
    val thumbnailUrl: String = "",
    val durationMs: Long = 0L,
    val syncStatus: String = SyncStatus.PENDING.name,
    val createdAt: Long = System.currentTimeMillis(),
    val lastError: String = "",
) {
    fun toLibraryTrack(): LibraryTrack = LibraryTrack(
        id = id,
        trackName = trackName,
        artistName = artistName,
        localPath = localPath,
        remoteUrl = remoteUrl,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs,
        syncStatus = runCatching { SyncStatus.valueOf(syncStatus) }.getOrDefault(SyncStatus.PENDING),
        lastError = lastError,
    )

    fun toPlayableTrack(): Track {
        val url = when {
            remoteUrl.isNotBlank() -> remoteUrl
            localPath.isNotBlank() -> "file://$localPath"
            else -> ""
        }
        return Track(
            trackId = "local_$id",
            trackName = trackName,
            artistName = artistName,
            imageUrl = thumbnailUrl,
            audioUrl = url,
            durationMs = durationMs,
        )
    }
}
