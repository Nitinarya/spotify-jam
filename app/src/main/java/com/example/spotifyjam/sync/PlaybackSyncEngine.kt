package com.example.spotifyjam.sync

import com.example.spotifyjam.data.player.JamPlayerController
import com.example.spotifyjam.domain.model.PlaybackState
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Applies Firebase playback state to the local ExoPlayer.
 * Debouncing is handled by the caller (ViewModel) when needed.
 */
@Singleton
class PlaybackSyncEngine @Inject constructor(
    private val player: JamPlayerController,
) {
    private var lastAppliedKey: String? = null

    fun apply(playback: PlaybackState) {
        if (!playback.hasTrack) {
            lastAppliedKey = null
            player.stop()
            return
        }
        val effective = playback.effectivePositionMs()
        val key = listOf(
            playback.trackId,
            playback.audioUrl,
            playback.isPlaying,
            playback.updatedAt,
            playback.positionMs,
        ).joinToString("|")
        if (key == lastAppliedKey) return
        lastAppliedKey = key
        player.applyRemoteState(
            audioUrl = playback.audioUrl,
            shouldPlay = playback.isPlaying,
            targetPositionMs = effective,
        )
    }

    fun reset() {
        lastAppliedKey = null
        player.stop()
    }
}
