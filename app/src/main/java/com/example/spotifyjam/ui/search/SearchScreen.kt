package com.example.spotifyjam.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.spotifyjam.domain.model.LibraryTrack
import com.example.spotifyjam.domain.model.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.done) {
        if (state.done) {
            viewModel.consumeDone()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add music") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.tab == SearchTab.JAMENDO,
                    onClick = { viewModel.selectTab(SearchTab.JAMENDO) },
                    label = { Text("Jamendo + Drive") },
                )
                FilterChip(
                    selected = state.tab == SearchTab.LIBRARY,
                    onClick = { viewModel.selectTab(SearchTab.LIBRARY) },
                    label = { Text("My uploads") },
                )
            }
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        when (state.tab) {
                            SearchTab.JAMENDO -> "Song, artist, or Drive file"
                            SearchTab.LIBRARY -> "Search uploads / Drive"
                        },
                    )
                },
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when (state.tab) {
                    SearchTab.JAMENDO ->
                        "Searches Jamendo and your Google Drive jam folder. Play now syncs to everyone in the room."
                    SearchTab.LIBRARY ->
                        "Local uploads plus matching files in Google Drive. Only cloud URLs can jam with friends."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            if (state.isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            } else {
                when (state.tab) {
                    SearchTab.JAMENDO -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.driveResults.isNotEmpty()) {
                                item(key = "hdr-drive") {
                                    SectionHeader("From Google Drive")
                                }
                                items(state.driveResults, key = { "d-${it.trackId}" }) { track ->
                                    TrackRow(
                                        track = track,
                                        isHost = state.isHost,
                                        onAdd = { viewModel.addToQueue(track) },
                                        onPlayNow = { viewModel.playNow(track) },
                                    )
                                }
                            }
                            if (state.results.isNotEmpty()) {
                                item(key = "hdr-jamendo") {
                                    SectionHeader("From Jamendo")
                                }
                                items(state.results, key = { "j-${it.trackId}" }) { track ->
                                    TrackRow(
                                        track = track,
                                        isHost = state.isHost,
                                        onAdd = { viewModel.addToQueue(track) },
                                        onPlayNow = { viewModel.playNow(track) },
                                    )
                                }
                            }
                        }
                    }

                    SearchTab.LIBRARY -> {
                        val filtered = state.filteredLibrary
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.driveResults.isNotEmpty()) {
                                item(key = "hdr-drive-lib") {
                                    SectionHeader("From Google Drive")
                                }
                                items(state.driveResults, key = { "d-${it.trackId}" }) { track ->
                                    TrackRow(
                                        track = track,
                                        isHost = state.isHost,
                                        onAdd = { viewModel.addToQueue(track) },
                                        onPlayNow = { viewModel.playNow(track) },
                                    )
                                }
                            }
                            if (filtered.isNotEmpty()) {
                                item(key = "hdr-local") {
                                    SectionHeader("On this phone")
                                }
                                items(filtered, key = { "l-${it.id}" }) { item ->
                                    LibraryTrackRow(
                                        item = item,
                                        isHost = state.isHost,
                                        onAdd = { viewModel.addLibraryToQueue(item) },
                                        onPlayNow = { viewModel.playLibraryNow(item) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            state.message?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun TrackRow(
    track: Track,
    isHost: Boolean,
    onAdd: () -> Unit,
    onPlayNow: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = track.imageUrl.ifBlank { null },
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(track.trackName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                track.artistName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        IconButton(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = "Add to queue")
        }
        if (isHost) {
            IconButton(onClick = onPlayNow) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play now")
            }
        }
    }
}

@Composable
private fun LibraryTrackRow(
    item: LibraryTrack,
    isHost: Boolean,
    onAdd: () -> Unit,
    onPlayNow: () -> Unit,
) {
    val enabled = item.isSynced
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (item.isSynced) Icons.Default.CloudDone else Icons.Default.CloudOff,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(item.trackName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                "${item.artistName} · ${item.syncStatus.name.lowercase()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        IconButton(onClick = onAdd, enabled = enabled) {
            Icon(Icons.Default.Add, contentDescription = "Add to queue")
        }
        if (isHost) {
            IconButton(onClick = onPlayNow, enabled = enabled) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play now")
            }
        }
    }
}
