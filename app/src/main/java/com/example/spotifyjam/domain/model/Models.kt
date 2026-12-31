package com.example.spotifyjam.domain.model

data class Track(
    val trackId: String,
    val trackName: String,
    val artistName: String,
    val imageUrl: String,
    val audioUrl: String,
    val durationMs: Long,
)

data class PlaybackState(
    val trackId: String = "",
    val audioUrl: String = "",
    val trackName: String = "",
    val artistName: String = "",
    val imageUrl: String = "",
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val updatedAt: Long = 0L,
) {
    fun effectivePositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (audioUrl.isBlank()) return 0L
        val base = positionMs.coerceAtLeast(0L)
        if (!isPlaying || updatedAt <= 0L) return base
        val advanced = base + (nowMs - updatedAt).coerceAtLeast(0L)
        return if (durationMs > 0L) advanced.coerceAtMost(durationMs) else advanced
    }

    val hasTrack: Boolean get() = audioUrl.isNotBlank()
}

data class QueueItem(
    val id: String,
    val track: Track,
    val addedBy: String,
    val addedAt: Long,
)

data class Member(
    val uid: String,
    val displayName: String,
    val joinedAt: Long,
    val isHost: Boolean,
)

data class JamRoom(
    val roomId: String,
    val code: String,
    val hostId: String,
    val createdAt: Long,
    val playback: PlaybackState = PlaybackState(),
    val members: List<Member> = emptyList(),
    val queue: List<QueueItem> = emptyList(),
)
