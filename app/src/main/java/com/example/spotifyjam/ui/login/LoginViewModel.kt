package com.example.spotifyjam.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.spotifyjam.data.auth.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val displayName: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val navigated: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        if (authRepository.currentUser != null) {
            _uiState.update { it.copy(navigated = true) }
        }
    }

    fun onNameChange(value: String) {
        _uiState.update { it.copy(displayName = value, error = null) }
    }

    fun continueAsGuest() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                authRepository.ensureSignedIn(_uiState.value.displayName.ifBlank { null })
            }.onSuccess {
                _uiState.update { it.copy(isLoading = false, navigated = true) }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(isLoading = false, error = e.message ?: "Sign-in failed")
                }
            }
        }
    }

    fun consumeNavigation() {
        _uiState.update { it.copy(navigated = false) }
    }
}
