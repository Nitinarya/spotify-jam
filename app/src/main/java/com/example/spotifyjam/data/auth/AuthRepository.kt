package com.example.spotifyjam.data.auth

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val auth: FirebaseAuth,
) {
    val currentUser: FirebaseUser? get() = auth.currentUser

    val authState: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        trySend(auth.currentUser)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    suspend fun ensureSignedIn(displayName: String? = null): FirebaseUser {
        val existing = auth.currentUser
        if (existing != null) {
            if (!displayName.isNullOrBlank() && existing.displayName.isNullOrBlank()) {
                existing.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(displayName.trim()).build(),
                ).await()
            }
            return existing
        }
        val result = auth.signInAnonymously().await()
        val user = result.user ?: error("Anonymous sign-in failed")
        if (!displayName.isNullOrBlank()) {
            user.updateProfile(
                UserProfileChangeRequest.Builder().setDisplayName(displayName.trim()).build(),
            ).await()
        }
        return user
    }

    fun displayNameOrGuest(): String =
        currentUser?.displayName?.takeIf { it.isNotBlank() } ?: "Guest"

    /** Firebase ID token for the library API (Drive/Aiven backend). */
    suspend fun idToken(forceRefresh: Boolean = false): String {
        val user = currentUser ?: error("Not signed in")
        return user.getIdToken(forceRefresh).await().token
            ?: error("Could not get Firebase ID token")
    }
}
