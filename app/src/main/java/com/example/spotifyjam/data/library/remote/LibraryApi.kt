package com.example.spotifyjam.data.library.remote

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface LibraryApi {
    @POST("v1/library/presign")
    suspend fun presign(@Body body: PresignRequest): PresignResponse

    @GET("v1/library/tracks")
    suspend fun listTracks(): ListTracksResponse

    @POST("v1/library/tracks")
    suspend fun saveTrack(@Body body: SaveTrackRequest): SaveTrackResponse

    @DELETE("v1/library/tracks/{id}")
    suspend fun deleteTrack(@Path("id") id: String)
}
