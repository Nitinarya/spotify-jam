package com.example.spotifyjam.ui.room

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.spotifyjam.data.auth.AuthRepository
import com.example.spotifyjam.data.player.JamPlayerController
import com.example.spotifyjam.data.room.RoomRepository
import com.example.spotifyjam.domain.model.JamRoom
import com.example.spotifyjam.sync.PlaybackSyncEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RoomUiState(
    val room: JamRoom? = null,
    val isHost: Boolean = false,
    val localPositionMs: Long = 0L,
    val error: String? = null,
    val left: Boolean = false,
)

@HiltViewModel
class RoomViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val roomRepository: RoomRepository,
    private val authRepository: AuthRepository,
    private val syncEngine: PlaybackSyncEngine,
    private val player: JamPlayerController,
) : ViewModel() {

    private val roomId: String = checkNotNull(savedStateHandle["roomId"])

    private val _uiState = MutableStateFlow(RoomUiState())
    val uiState: StateFlow<RoomUiState> = _uiState.asStateFlow()

    private var positionTicker: Job? = null

    init {
        viewModelScope.launch {
            roomRepository.observeRoom(roomId).collect { room ->
                if (room == null) {
                    _uiState.update { it.copy(error = "Room closed", left = true) }
                    syncEngine.reset()
                    return@collect
                }
                val uid = authRepository.currentUser?.uid
                val isHost = uid != null && uid == room.hostId
                syncEngine.apply(room.playback)
                _uiState.update {
                    it.copy(
                        room = room,
                        isHost = isHost,
                        localPositionMs = room.playback.effectivePositionMs(),
                        error = null,
                    )
                }
            }
        }
        positionTicker = viewModelScope.launch {
            while (isActive) {
                delay(500)
                val playback = _uiState.value.room?.playback
                if (playback?.hasTrack == true && playback.isPlaying) {
                    _uiState.update {
                        it.copy(localPositionMs = playback.effectivePositionMs())
                    }
                }
            }
        }
    }

    fun togglePlayPause() {
        val room = _uiState.value.room ?: return
        if (!_uiState.value.isHost) return
        viewModelScope.launch {
            runCatching {
                val playing = room.playback.isPlaying
                val pos = if (playing) player.currentPositionMs else room.playback.effectivePositionMs()
                roomRepository.updateTransport(roomId, isPlaying = !playing, positionMs = pos)
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        if (!_uiState.value.isHost) return
        val playing = _uiState.value.room?.playback?.isPlaying ?: false
        viewModelScope.launch {
            runCatching {
                roomRepository.seek(roomId, positionMs, isPlaying = playing)
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    fun skipNext() {
        if (!_uiState.value.isHost) return
        viewModelScope.launch {
            runCatching {
                roomRepository.playNextFromQueue(roomId)
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.message ?: "Queue empty") }
            }
        }
    }

    fun leave() {
        viewModelScope.launch {
            runCatching { roomRepository.leaveRoom(roomId) }
            syncEngine.reset()
            _uiState.update { it.copy(left = true) }
        }
    }

    override fun onCleared() {
        positionTicker?.cancel()
        // Keep player if navigating to search; only reset on leave.
        super.onCleared()
    }
}
