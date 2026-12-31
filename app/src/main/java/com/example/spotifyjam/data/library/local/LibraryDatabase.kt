package com.example.spotifyjam.data.library.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [LocalTrackEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun localTrackDao(): LocalTrackDao
}
