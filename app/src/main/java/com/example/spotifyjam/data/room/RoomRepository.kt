package com.example.spotifyjam.data.room

import com.example.spotifyjam.data.auth.AuthRepository
import com.example.spotifyjam.domain.model.JamRoom
import com.example.spotifyjam.domain.model.Member
import com.example.spotifyjam.domain.model.PlaybackState
import com.example.spotifyjam.domain.model.QueueItem
import com.example.spotifyjam.domain.model.Track
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class RoomRepository @Inject constructor(
    private val database: FirebaseDatabase,
    private val authRepository: AuthRepository,
) {
    private val roomsRef get() = database.getReference("rooms")
    private val codesRef get() = database.getReference("roomCodes")

    suspend fun createRoom(): Result<JamRoom> = runCatching {
        val user = authRepository.currentUser ?: error("Not signed in")
        val roomId = roomsRef.push().key ?: error("Could not allocate room id")
        val code = generateUniqueCode()
        val displayName = authRepository.displayNameOrGuest()
        val now = System.currentTimeMillis()

        val roomPayload = mapOf(
            "code" to code,
            "hostId" to user.uid,
            "createdAt" to now,
            "playback" to emptyPlaybackMap(),
            "members" to mapOf(
                user.uid to mapOf(
                    "displayName" to displayName,
                    "joinedAt" to now,
                    "isHost" to true,
                ),
            ),
        )
        roomsRef.child(roomId).setValue(roomPayload).await()
        codesRef.child(code).setValue(roomId).await()

        JamRoom(
            roomId = roomId,
            code = code,
            hostId = user.uid,
            createdAt = now,
            members = listOf(
                Member(user.uid, displayName, now, isHost = true),
            ),
        )
    }

    suspend fun joinRoom(codeInput: String): Result<JamRoom> = runCatching {
        val user = authRepository.currentUser ?: error("Not signed in")
        val code = codeInput.trim().uppercase()
        require(code.length in 4..6) { "Enter a valid room code" }

        val roomId = codesRef.child(code).get().await().getValue(String::class.java)
            ?: error("Room not found")
        val roomSnap = roomsRef.child(roomId).get().await()
        if (!roomSnap.exists()) error("Room not found")

        val displayName = authRepository.displayNameOrGuest()
        val hostId = roomSnap.child("hostId").getValue(String::class.java).orEmpty()
        val member = mapOf(
            "displayName" to displayName,
            "joinedAt" to System.currentTimeMillis(),
            "isHost" to (user.uid == hostId),
        )
        roomsRef.child(roomId).child("members").child(user.uid).setValue(member).await()
        parseRoom(roomId, roomSnap) ?: error("Invalid room data")
    }

    fun observeRoom(roomId: String): Flow<JamRoom?> = callbackFlow {
        val ref = roomsRef.child(roomId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(parseRoom(roomId, snapshot))
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    suspend fun leaveRoom(roomId: String) {
        val user = authRepository.currentUser ?: return
        val roomRef = roomsRef.child(roomId)
        val snap = roomRef.get().await()
        if (!snap.exists()) return

        val hostId = snap.child("hostId").getValue(String::class.java)
        roomRef.child("members").child(user.uid).removeValue().await()

        if (hostId == user.uid) {
            val remaining = snap.child("members").children
                .filter { it.key != user.uid }
                .sortedBy { it.child("joinedAt").getValue(Long::class.java) ?: Long.MAX_VALUE }
            val nextHost = remaining.firstOrNull()
            if (nextHost == null) {
                val code = snap.child("code").getValue(String::class.java)
                roomRef.removeValue().await()
                if (!code.isNullOrBlank()) codesRef.child(code).removeValue().await()
            } else {
                roomRef.child("hostId").setValue(nextHost.key).await()
                roomRef.child("members").child(nextHost.key!!).child("isHost").setValue(true).await()
            }
        }
    }

    suspend fun setPlayback(roomId: String, track: Track, positionMs: Long = 0L, isPlaying: Boolean = true) {
        requireHost(roomId)
        val payload = mapOf(
            "trackId" to track.trackId,
            "audioUrl" to track.audioUrl,
            "trackName" to track.trackName,
            "artistName" to track.artistName,
            "imageUrl" to track.imageUrl,
            "durationMs" to track.durationMs,
            "isPlaying" to isPlaying,
            "positionMs" to positionMs,
            "updatedAt" to ServerValue.TIMESTAMP,
        )
        roomsRef.child(roomId).child("playback").setValue(payload).await()
    }

    suspend fun updateTransport(roomId: String, isPlaying: Boolean, positionMs: Long) {
        requireHost(roomId)
        val updates = mapOf(
            "isPlaying" to isPlaying,
            "positionMs" to positionMs,
            "updatedAt" to ServerValue.TIMESTAMP,
        )
        roomsRef.child(roomId).child("playback").updateChildren(updates).await()
    }

    suspend fun seek(roomId: String, positionMs: Long, isPlaying: Boolean) {
        updateTransport(roomId, isPlaying = isPlaying, positionMs = positionMs)
    }

    suspend fun addToQueue(roomId: String, track: Track) {
        val user = authRepository.currentUser ?: error("Not signed in")
        val itemId = UUID.randomUUID().toString()
        val payload = mapOf(
            "trackId" to track.trackId,
            "audioUrl" to track.audioUrl,
            "trackName" to track.trackName,
            "artistName" to track.artistName,
            "imageUrl" to track.imageUrl,
            "durationMs" to track.durationMs,
            "addedBy" to user.uid,
            "addedAt" to System.currentTimeMillis(),
        )
        roomsRef.child(roomId).child("queue").child(itemId).setValue(payload).await()
    }

    suspend fun playNextFromQueue(roomId: String) {
        requireHost(roomId)
        val queueSnap = roomsRef.child(roomId).child("queue").get().await()
        val next = queueSnap.children
            .sortedBy { it.child("addedAt").getValue(Long::class.java) ?: 0L }
            .firstOrNull() ?: error("Queue is empty")
        val track = Track(
            trackId = next.child("trackId").getValue(String::class.java).orEmpty(),
            trackName = next.child("trackName").getValue(String::class.java).orEmpty(),
            artistName = next.child("artistName").getValue(String::class.java).orEmpty(),
            imageUrl = next.child("imageUrl").getValue(String::class.java).orEmpty(),
            audioUrl = next.child("audioUrl").getValue(String::class.java).orEmpty(),
            durationMs = next.child("durationMs").getValue(Long::class.java) ?: 0L,
        )
        setPlayback(roomId, track)
        next.ref.removeValue().await()
    }

    private suspend fun requireHost(roomId: String) {
        val uid = authRepository.currentUser?.uid ?: error("Not signed in")
        val hostId = roomsRef.child(roomId).child("hostId").get().await().getValue(String::class.java)
        require(uid == hostId) { "Only the host can control playback" }
    }

    private suspend fun generateUniqueCode(): String {
        repeat(12) {
            val code = buildString {
                repeat(4) { append(CODE_CHARS[Random.nextInt(CODE_CHARS.length)]) }
            }
            val existing = codesRef.child(code).get().await()
            if (!existing.exists()) return code
        }
        error("Could not generate room code")
    }

    private fun emptyPlaybackMap(): Map<String, Any> = mapOf(
        "trackId" to "",
        "audioUrl" to "",
        "trackName" to "",
        "artistName" to "",
        "imageUrl" to "",
        "durationMs" to 0L,
        "isPlaying" to false,
        "positionMs" to 0L,
        "updatedAt" to 0L,
    )

    private fun parseRoom(roomId: String, snapshot: DataSnapshot): JamRoom? {
        if (!snapshot.exists()) return null
        val code = snapshot.child("code").getValue(String::class.java) ?: return null
        val hostId = snapshot.child("hostId").getValue(String::class.java).orEmpty()
        val createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: 0L
        val playbackSnap = snapshot.child("playback")
        val playback = PlaybackState(
            trackId = playbackSnap.child("trackId").getValue(String::class.java).orEmpty(),
            audioUrl = playbackSnap.child("audioUrl").getValue(String::class.java).orEmpty(),
            trackName = playbackSnap.child("trackName").getValue(String::class.java).orEmpty(),
            artistName = playbackSnap.child("artistName").getValue(String::class.java).orEmpty(),
            imageUrl = playbackSnap.child("imageUrl").getValue(String::class.java).orEmpty(),
            durationMs = playbackSnap.child("durationMs").getValue(Long::class.java) ?: 0L,
            isPlaying = playbackSnap.child("isPlaying").getValue(Boolean::class.java) ?: false,
            positionMs = playbackSnap.child("positionMs").getValue(Long::class.java) ?: 0L,
            updatedAt = playbackSnap.child("updatedAt").getValue(Long::class.java) ?: 0L,
        )
        val members = snapshot.child("members").children.mapNotNull { child ->
            val uid = child.key ?: return@mapNotNull null
            Member(
                uid = uid,
                displayName = child.child("displayName").getValue(String::class.java) ?: "Guest",
                joinedAt = child.child("joinedAt").getValue(Long::class.java) ?: 0L,
                isHost = child.child("isHost").getValue(Boolean::class.java)
                    ?: (uid == hostId),
            )
        }.sortedBy { it.joinedAt }
        val queue = snapshot.child("queue").children.mapNotNull { child ->
            val id = child.key ?: return@mapNotNull null
            QueueItem(
                id = id,
                track = Track(
                    trackId = child.child("trackId").getValue(String::class.java).orEmpty(),
                    trackName = child.child("trackName").getValue(String::class.java).orEmpty(),
                    artistName = child.child("artistName").getValue(String::class.java).orEmpty(),
                    imageUrl = child.child("imageUrl").getValue(String::class.java).orEmpty(),
                    audioUrl = child.child("audioUrl").getValue(String::class.java).orEmpty(),
                    durationMs = child.child("durationMs").getValue(Long::class.java) ?: 0L,
                ),
                addedBy = child.child("addedBy").getValue(String::class.java).orEmpty(),
                addedAt = child.child("addedAt").getValue(Long::class.java) ?: 0L,
            )
        }.sortedBy { it.addedAt }
        return JamRoom(
            roomId = roomId,
            code = code,
            hostId = hostId,
            createdAt = createdAt,
            playback = playback,
            members = members,
            queue = queue,
        )
    }

    companion object {
        private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
