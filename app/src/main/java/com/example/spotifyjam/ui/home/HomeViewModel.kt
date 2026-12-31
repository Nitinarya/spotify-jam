package com.example.spotifyjam.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.spotifyjam.data.auth.AuthRepository
import com.example.spotifyjam.data.room.RoomRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val displayName: String = "",
    val joinCode: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val openRoomId: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val roomRepository: RoomRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(displayName = authRepository.displayNameOrGuest()),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    fun onJoinCodeChange(value: String) {
        _uiState.update {
            it.copy(joinCode = value.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6), error = null)
        }
    }

    fun createRoom() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            roomRepository.createRoom()
                .onSuccess { room ->
                    _uiState.update { it.copy(isLoading = false, openRoomId = room.roomId) }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isLoading = false, error = e.message ?: "Could not create room")
                    }
                }
        }
    }

    fun joinRoom() {
        val code = _uiState.value.joinCode
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            roomRepository.joinRoom(code)
                .onSuccess { room ->
                    _uiState.update { it.copy(isLoading = false, openRoomId = room.roomId) }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isLoading = false, error = e.message ?: "Could not join room")
                    }
                }
        }
    }

    fun consumeNavigation() {
        _uiState.update { it.copy(openRoomId = null) }
    }
}
