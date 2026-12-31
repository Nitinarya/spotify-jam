package com.example.spotifyjam.data.jamendo

import com.google.gson.annotations.SerializedName

data class JamendoTracksResponse(
    @SerializedName("results") val results: List<JamendoTrackDto> = emptyList(),
)

data class JamendoTrackDto(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("artist_name") val artistName: String = "",
    @SerializedName("image") val image: String = "",
    @SerializedName("audio") val audio: String = "",
    @SerializedName("duration") val durationSeconds: Long = 0L,
)