package com.example.spotifyjam.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.spotifyjam.data.library.LibraryRepository
import com.example.spotifyjam.data.library.LibrarySyncScheduler
import com.example.spotifyjam.data.library.NetworkMonitor
import com.example.spotifyjam.domain.model.LibraryTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val tracks: List<LibraryTrack> = emptyList(),
    val isOnline: Boolean = true,
    val isImporting: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val titleInput: String = "",
    val artistInput: String = "",
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val syncScheduler: LibrarySyncScheduler,
    networkMonitor: NetworkMonitor,
) : ViewModel() {

    private val _form = MutableStateFlow(LibraryUiState())

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryRepository.observeLibrary(),
        networkMonitor.isOnline,
        _form,
    ) { tracks, online, form ->
        form.copy(tracks = tracks, isOnline = online)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LibraryUiState(),
    )

    fun onTitleChange(value: String) {
        _form.update { it.copy(titleInput = value, error = null) }
    }

    fun onArtistChange(value: String) {
        _form.update { it.copy(artistInput = value, error = null) }
    }

    fun importAudio(uri: Uri) {
        viewModelScope.launch {
            _form.update { it.copy(isImporting = true, error = null, message = null) }
            libraryRepository.importTrack(
                uri = uri,
                title = _form.value.titleInput,
                artist = _form.value.artistInput,
            ).onSuccess {
                val online = uiState.value.isOnline
                _form.update {
                    it.copy(
                        isImporting = false,
                        message = if (online) {
                            "Saved. Uploading to cloud…"
                        } else {
                            "Saved locally. Will upload when online."
                        },
                        titleInput = "",
                        artistInput = "",
                    )
                }
                if (online) {
                    // Prefer in-process sync so Storage errors show under the track immediately.
                    libraryRepository.syncPendingUploads()
                        .onSuccess { count ->
                            _form.update {
                                it.copy(
                                    message = if (count > 0) {
                                        "Synced $count song(s)"
                                    } else {
                                        "Saved. Tap Sync if status is still pending."
                                    },
                                )
                            }
                        }
                        .onFailure { e ->
                            _form.update {
                                it.copy(message = null, error = e.message ?: "Upload failed")
                            }
                        }
                } else {
                    syncScheduler.enqueueSync()
                }
            }.onFailure { e ->
                _form.update {
                    it.copy(isImporting = false, error = e.message ?: "Import failed")
                }
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _form.update { it.copy(message = "Sync started…", error = null) }
            // Run in-process so hung WorkManager jobs / orphaned SYNCING rows can recover,
            // and Firebase errors surface in the UI instead of staying on "Uploading…".
            libraryRepository.syncPendingUploads()
                .onSuccess { count ->
                    _form.update {
                        it.copy(
                            message = when {
                                count > 0 -> "Synced $count song(s)"
                                else -> "Nothing to sync (or already synced)"
                            },
                        )
                    }
                    syncScheduler.enqueueSync()
                }
                .onFailure { e ->
                    _form.update {
                        it.copy(
                            message = null,
                            error = e.message ?: "Sync failed",
                        )
                    }
                }
        }
    }

    fun delete(trackId: String) {
        viewModelScope.launch {
            runCatching { libraryRepository.deleteTrack(trackId) }
                .onFailure { e ->
                    _form.update { it.copy(error = e.message) }
                }
        }
    }

    fun clearMessage() {
        _form.update { it.copy(message = null, error = null) }
    }
}
