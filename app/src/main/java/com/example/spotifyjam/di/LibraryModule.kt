package com.example.spotifyjam.di

import android.content.Context
import androidx.room.Room
import com.example.spotifyjam.BuildConfig
import com.example.spotifyjam.data.library.local.LibraryDatabase
import com.example.spotifyjam.data.library.local.LocalTrackDao
import com.example.spotifyjam.data.library.remote.LibraryApi
import com.example.spotifyjam.data.library.remote.LibraryAuthInterceptor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object LibraryModule {

    @Provides
    @Singleton
    fun provideLibraryDatabase(
        @ApplicationContext context: Context,
    ): LibraryDatabase = Room.databaseBuilder(
        context,
        LibraryDatabase::class.java,
        "jam_library.db",
    ).fallbackToDestructiveMigration(dropAllTables = true)
        .build()

    @Provides
    fun provideLocalTrackDao(db: LibraryDatabase): LocalTrackDao = db.localTrackDao()

    @Provides
    @Singleton
    @Named("libraryHttp")
    fun provideLibraryOkHttp(
        authInterceptor: LibraryAuthInterceptor,
    ): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        return OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    @Named("s3UploadClient")
    fun provideS3UploadClient(): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        return OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    fun provideLibraryApi(
        @Named("libraryHttp") client: OkHttpClient,
    ): LibraryApi {
        val base = BuildConfig.LIBRARY_API_BASE_URL.let { url ->
            if (url.endsWith("/")) url else "$url/"
        }
        return Retrofit.Builder()
            .baseUrl(base)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(LibraryApi::class.java)
    }
}
