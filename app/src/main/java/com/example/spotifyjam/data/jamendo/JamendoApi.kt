package com.example.spotifyjam.data.jamendo

import retrofit2.http.GET
import retrofit2.http.Query

interface JamendoApi {
    @GET("tracks/")
    suspend fun searchTracks(
        @Query("client_id") clientId: String,
        @Query("format") format: String = "json",
        @Query("namesearch") nameSearch: String,
        @Query("limit") limit: Int = 20,
        @Query("include") include: String = "musicinfo",
    ): JamendoTracksResponse
}
