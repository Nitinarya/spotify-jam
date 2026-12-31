package com.example.spotifyjam.data.library.remote

import com.google.gson.annotations.SerializedName

data class PresignRequest(
    val trackId: String,
    val fileName: String,
    val contentType: String = "audio/mpeg",
)

data class PresignResponse(
    val uploadUrl: String,
    val objectKey: String,
    val contentType: String? = null,
    val remoteUrl: String? = null,
)

data class SaveTrackRequest(
    val id: String,
    val trackName: String,
    val artistName: String,
    val durationMs: Long,
    val objectKey: String,
    val thumbnailUrl: String = "",
)

data class RemoteLibraryTrackDto(
    val id: String,
    val ownerUid: String? = null,
    val trackName: String,
    val artistName: String? = null,
    val durationMs: Long? = null,
    val objectKey: String? = null,
    val remoteUrl: String,
    val thumbnailUrl: String? = null,
)

data class SaveTrackResponse(
    val track: RemoteLibraryTrackDto,
)

data class ListTracksResponse(
    val tracks: List<RemoteLibraryTrackDto> = emptyList(),
)

data class ApiErrorBody(
    @SerializedName("error") val error: String? = null,
)
