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
import kotlinx.coroutines.async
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
    /** Jamendo catalog hits. */
    val results: List<Track> = emptyList(),
    /** Shared Google Drive folder hits (stream URLs ready for jam). */
    val driveResults: List<Track> = emptyList(),
    val library: List<LibraryTrack> = emptyList(),
    val isLoading: Boolean = false,
    val isHost: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val done: Boolean = false,
) {
    val filteredLibrary: List<LibraryTrack>
        get() {
            val q = query.trim()
            if (q.isEmpty()) return library
            return library.filter {
                it.trackName.contains(q, ignoreCase = true) ||
                    it.artistName.contains(q, ignoreCase = true)
            }
        }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val jamendoRepository: JamendoRepository,
    private val roomRepository: RoomRepository,
    private val libraryRepository: LibraryRepository,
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
        // Re-run search when switching tabs so Drive/Jamendo stay in sync with the query.
        onQueryChange(_form.value.query)
    }

    fun onQueryChange(value: String) {
        _form.update { it.copy(query = value, error = null, message = null) }
        searchJob?.cancel()
        val q = value.trim()
        if (q.length < 2) {
            _form.update {
                it.copy(
                    results = emptyList(),
                    driveResults = emptyList(),
                    isLoading = false,
                )
            }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _form.update { it.copy(isLoading = true, error = null) }

            val driveDeferred = async { libraryRepository.searchDrive(q) }
            val jamendoDeferred = async {
                if (_form.value.tab == SearchTab.JAMENDO) {
                    jamendoRepository.search(q)
                } else {
                    Result.success(emptyList())
                }
            }

            val drive = driveDeferred.await()
            val jamendo = jamendoDeferred.await()

            val driveTracks = drive.getOrDefault(emptyList())
            val jamendoTracks = jamendo.getOrDefault(emptyList())
            val errors = listOfNotNull(
                drive.exceptionOrNull()?.message?.let { "Drive: $it" },
                jamendo.exceptionOrNull()?.message?.let { "Jamendo: $it" },
            )

            _form.update {
                it.copy(
                    isLoading = false,
                    driveResults = driveTracks,
                    results = jamendoTracks,
                    error = errors.takeIf { e -> e.isNotEmpty() && driveTracks.isEmpty() && jamendoTracks.isEmpty() }
                        ?.joinToString(" · "),
                )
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
