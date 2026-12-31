package com.example.spotifyjam.ui.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.spotifyjam.data.jamendo.JamendoRepository
import com.example.spotifyjam.data.library.LibraryRepository
import com.example.spotifyjam.data.room.RoomRepository
import com.example.spotifyjam.domain.model.LibraryTrack
import com.example.spotifyjam.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SearchTab { JAMENDO, LIBRARY }

data class SearchUiState(
    val tab: SearchTab = SearchTab.JAMENDO,
    val query: String = "",
    val results: List<Track> = emptyList(),
    val library: List<LibraryTrack> = emptyList(),
    val isLoading: Boolean = false,
    val isHost: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val done: Boolean = false,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val jamendoRepository: JamendoRepository,
    private val roomRepository: RoomRepository,
    libraryRepository: LibraryRepository,
) : ViewModel() {

    private val roomId: String = checkNotNull(savedStateHandle["roomId"])
    private val isHostArg: Boolean = when (val raw = savedStateHandle.get<Any>("isHost")) {
        is Boolean -> raw
        is String -> raw.toBooleanStrictOrNull() ?: false
        else -> false
    }

    private val _form = MutableStateFlow(SearchUiState(isHost = isHostArg))

    val uiState: StateFlow<SearchUiState> = combine(
        _form,
        libraryRepository.observeLibrary(),
    ) { form, library ->
        form.copy(library = library)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SearchUiState(isHost = isHostArg),
    )

    private var searchJob: Job? = null

    fun selectTab(tab: SearchTab) {
        _form.update { it.copy(tab = tab, error = null, message = null) }
    }

    fun onQueryChange(value: String) {
        _form.update { it.copy(query = value, error = null, message = null) }
        searchJob?.cancel()
        if (_form.value.tab != SearchTab.JAMENDO) return
        if (value.trim().length < 2) {
            _form.update { it.copy(results = emptyList(), isLoading = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _form.update { it.copy(isLoading = true) }
            jamendoRepository.search(value)
                .onSuccess { tracks ->
                    _form.update { it.copy(isLoading = false, results = tracks) }
                }
                .onFailure { e ->
                    _form.update {
                        it.copy(
                            isLoading = false,
                            error = e.message ?: "Search failed",
                            results = emptyList(),
                        )
                    }
                }
        }
    }

    fun addToQueue(track: Track) {
        viewModelScope.launch {
            runCatching {
                requireShareable(track)
                roomRepository.addToQueue(roomId, track)
            }.onSuccess {
                _form.update { it.copy(message = "Added to queue: ${track.trackName}") }
            }.onFailure { e ->
                _form.update { it.copy(error = e.message) }
            }
        }
    }

    fun addLibraryToQueue(item: LibraryTrack) {
        addToQueue(item.toJamTrack())
    }

    fun playNow(track: Track) {
        if (!_form.value.isHost) return
        viewModelScope.launch {
            runCatching {
                requireShareable(track)
                roomRepository.setPlayback(roomId, track)
            }.onSuccess {
                _form.update { it.copy(done = true) }
            }.onFailure { e ->
                _form.update { it.copy(error = e.message) }
            }
        }
    }

    fun playLibraryNow(item: LibraryTrack) {
        playNow(item.toJamTrack())
    }

    fun consumeDone() {
        _form.update { it.copy(done = false) }
    }

    private fun requireShareable(track: Track) {
        require(track.audioUrl.isNotBlank()) { "No audio URL" }
        require(!track.audioUrl.startsWith("file://")) {
            "Upload must finish syncing before sharing in a jam (friends need cloud URL)."
        }
    }
}
