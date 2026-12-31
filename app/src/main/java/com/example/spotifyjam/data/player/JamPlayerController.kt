package com.example.spotifyjam.data.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JamPlayerController @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        playWhenReady = false
        repeatMode = Player.REPEAT_MODE_OFF
    }

    private var currentUrl: String? = null

    val currentPositionMs: Long get() = player.currentPosition.coerceAtLeast(0L)
    val isPlaying: Boolean get() = player.isPlaying

    fun applyRemoteState(
        audioUrl: String,
        shouldPlay: Boolean,
        targetPositionMs: Long,
    ) {
        if (audioUrl.isBlank()) {
            stop()
            return
        }
        if (currentUrl != audioUrl) {
            currentUrl = audioUrl
            player.setMediaItem(MediaItem.fromUri(audioUrl))
            player.prepare()
            player.seekTo(targetPositionMs.coerceAtLeast(0L))
        } else {
            val drift = kotlin.math.abs(player.currentPosition - targetPositionMs)
            if (drift > SEEK_THRESHOLD_MS) {
                player.seekTo(targetPositionMs.coerceAtLeast(0L))
            }
        }
        player.playWhenReady = shouldPlay
    }

    fun pauseLocal() {
        player.playWhenReady = false
    }

    fun stop() {
        currentUrl = null
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        player.release()
    }

    companion object {
        private const val SEEK_THRESHOLD_MS = 1_200L
    }
}
