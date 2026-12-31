package com.example.spotifyjam.data.jamendo

import com.example.spotifyjam.BuildConfig
import com.example.spotifyjam.domain.model.Track
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JamendoRepository @Inject constructor(
    private val api: JamendoApi,
) {
    suspend fun search(query: String): Result<List<Track>> = runCatching {
        require(BuildConfig.JAMENDO_CLIENT_ID != "YOUR_JAMENDO_CLIENT_ID") {
            "Set jamendo.client.id in local.properties"
        }
        val response = api.searchTracks(
            clientId = BuildConfig.JAMENDO_CLIENT_ID,
            nameSearch = query.trim(),
        )
        response.results
            .filter { it.audio.isNotBlank() && it.id.isNotBlank() }
            .map { dto ->
                Track(
                    trackId = dto.id,
                    trackName = dto.name,
                    artistName = dto.artistName,
                    imageUrl = dto.image,
                    audioUrl = dto.audio,
                    durationMs = dto.durationSeconds * 1000L,
                )
            }
    }
}
