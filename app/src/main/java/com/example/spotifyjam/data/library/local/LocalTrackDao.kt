package com.example.spotifyjam.data.library.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalTrackDao {
    @Query("SELECT * FROM local_tracks WHERE ownerUid = :uid ORDER BY createdAt DESC")
    fun observeForUser(uid: String): Flow<List<LocalTrackEntity>>

    @Query("SELECT * FROM local_tracks WHERE ownerUid = :uid ORDER BY createdAt DESC")
    suspend fun getForUser(uid: String): List<LocalTrackEntity>

    @Query(
        """
        SELECT * FROM local_tracks
        WHERE ownerUid = :uid AND syncStatus IN ('PENDING', 'FAILED', 'SYNCING')
        ORDER BY createdAt ASC
        """,
    )
    suspend fun getPendingForUser(uid: String): List<LocalTrackEntity>

    @Query("SELECT * FROM local_tracks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: LocalTrackEntity)

    @Query(
        """
        UPDATE local_tracks
        SET syncStatus = :status,
            remoteUrl = :remoteUrl,
            storagePath = :storagePath,
            thumbnailUrl = :thumbnailUrl,
            lastError = :lastError
        WHERE id = :id
        """,
    )
    suspend fun updateSync(
        id: String,
        status: String,
        remoteUrl: String,
        storagePath: String,
        thumbnailUrl: String,
        lastError: String,
    )

    @Query("DELETE FROM local_tracks WHERE id = :id")
    suspend fun delete(id: String)
}
