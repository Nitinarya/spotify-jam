package com.example.spotifyjam.domain.model

enum class SyncStatus {
    PENDING,
    SYNCING,
    SYNCED,
    FAILED,
}

data class LibraryTrack(
    val id: String,
    val trackName: String,
    val artistName: String,
    val localPath: String,
    val remoteUrl: String,
    val thumbnailUrl: String = "",
    val durationMs: Long,
    val syncStatus: SyncStatus,
    val lastError: String = "",
) {
    val isSynced: Boolean get() = syncStatus == SyncStatus.SYNCED && remoteUrl.isNotBlank()

    fun toJamTrack(): Track {
        val url = when {
            remoteUrl.isNotBlank() -> remoteUrl
            localPath.isNotBlank() -> "file://$localPath"
            else -> ""
        }
        return Track(
            trackId = "local_$id",
            trackName = trackName,
            artistName = artistName.ifBlank { "Uploaded" },
            imageUrl = thumbnailUrl,
            audioUrl = url,
            durationMs = durationMs,
        )
    }
}
