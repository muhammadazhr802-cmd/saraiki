package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.data.model.AudioTranscription
import com.example.data.model.ChatMessage
import com.example.data.model.ChatModelOption
import com.example.data.model.ChatSession
import com.example.data.model.LiveVoiceOption
import com.example.data.model.MusicTrack
import com.example.data.model.UserProfile
import com.example.data.model.VoiceSession
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StudioFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireAuthorizedUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId && expectedUserId.isNotBlank()) {
            "Signed-in user mismatch; refusing cross-user Firestore operation."
        }
        return uid
    }

    private fun <T> Flow<T>.logAndRethrowFirestoreErrors(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            requireAuthorizedUserId(uid)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            val safeName = (user.displayName?.takeIf { it.isNotBlank() } ?: "Studio Creator").take(100)
            val safeEmail = (user.email ?: "").take(150)

            if (!snapshot.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "preferredChatModel" to ChatModelOption.HYDROGEN.modelId,
                    "preferredVoice" to LiveVoiceOption.AOEDE.voiceName,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.GET, path)
        )
    }

    suspend fun updatePreferences(
        userId: String,
        preferredChatModel: String,
        preferredVoice: String
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val validModel = ChatModelOption.fromId(preferredChatModel).modelId
            val validVoice = preferredVoice.trim().take(40).ifBlank { LiveVoiceOption.AOEDE.voiceName }
            db.collection("users").document(uid)
                .update(
                    mapOf(
                        "preferredChatModel" to validModel,
                        "preferredVoice" to validVoice,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeChatSessions(userId: String): Flow<List<ChatSession>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/chatSessions"
        emitAll(
            db.collection("users").document(uid).collection("chatSessions")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun createChatSession(
        userId: String,
        title: String,
        modelId: String,
        personaName: String,
        systemInstruction: String
    ): Result<String> {
        var path = "users/$userId/chatSessions"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val docRef = db.collection("users").document(uid).collection("chatSessions").document()
            path = docRef.path
            val safeTitle = title.trim().ifBlank { "New Studio Chat" }.take(120)
            val safeModel = ChatModelOption.fromId(modelId).modelId
            val safePersona = personaName.trim().ifBlank { "Acoustic Producer" }.take(60)
            val safeInstruction = systemInstruction.trim().take(2000)

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "modelId" to safeModel,
                "personaName" to safePersona,
                "systemInstruction" to safeInstruction,
                "lastMessagePreview" to "Ready to collaborate",
                "messageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateChatSessionConfig(
        userId: String,
        sessionId: String,
        title: String,
        modelId: String,
        personaName: String,
        systemInstruction: String
    ): Result<Unit> {
        val path = "users/$userId/chatSessions/$sessionId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            val safeTitle = title.trim().ifBlank { "Studio Chat" }.take(120)
            val safeModel = ChatModelOption.fromId(modelId).modelId
            val safePersona = personaName.trim().ifBlank { "Acoustic Producer" }.take(60)
            val safeInstruction = systemInstruction.trim().take(2000)

            db.collection("users").document(uid)
                .collection("chatSessions").document(sessionId)
                .update(
                    mapOf(
                        "title" to safeTitle,
                        "modelId" to safeModel,
                        "personaName" to safePersona,
                        "systemInstruction" to safeInstruction,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteChatSession(userId: String, sessionId: String): Result<Unit> {
        val path = "users/$userId/chatSessions/$sessionId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            val sessionRef = db.collection("users").document(uid)
                .collection("chatSessions").document(sessionId)
            val messages = sessionRef.collection("messages").get().await()
            for (doc in messages.documents) {
                doc.reference.delete().await()
            }
            sessionRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(userId: String, sessionId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireAuthorizedUserId(userId)
        require(sessionId.isNotBlank()) { "Session ID must not be blank." }
        val path = "users/$uid/chatSessions/$sessionId/messages"
        emitAll(
            db.collection("users").document(uid)
                .collection("chatSessions").document(sessionId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun addChatMessage(
        userId: String,
        sessionId: String,
        role: String,
        text: String,
        modelId: String,
        updatedMessageCount: Long
    ): Result<Unit> {
        var path = "users/$userId/chatSessions/$sessionId/messages"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            val safeRole = if (role == "model") "model" else "user"
            val safeText = text.trim().take(20000)
            require(safeText.isNotEmpty()) { "Message text cannot be empty." }
            val safeModel = modelId.trim().ifBlank { ChatModelOption.HYDROGEN.modelId }.take(60)

            val sessionRef = db.collection("users").document(uid)
                .collection("chatSessions").document(sessionId)
            val msgRef = sessionRef.collection("messages").document()
            path = msgRef.path

            val msgPayload = mapOf(
                "userId" to uid,
                "sessionId" to sessionId,
                "role" to safeRole,
                "text" to safeText,
                "modelId" to safeModel,
                "createdAt" to FieldValue.serverTimestamp()
            )
            msgRef.set(msgPayload).await()

            sessionRef.update(
                mapOf(
                    "lastMessagePreview" to safeText.replace('\n', ' ').take(280),
                    "messageCount" to updatedMessageCount.coerceIn(0L, 5000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeVoiceSessions(userId: String): Flow<List<VoiceSession>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/voiceSessions"
        emitAll(
            db.collection("users").document(uid).collection("voiceSessions")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VoiceSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun saveVoiceSession(
        userId: String,
        modelId: String,
        voiceName: String,
        systemInstruction: String,
        transcript: String,
        durationSeconds: Long
    ): Result<Unit> {
        var path = "users/$userId/voiceSessions"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val safeTranscript = transcript.trim().take(20000)
            require(safeTranscript.isNotEmpty()) { "Voice transcript cannot be empty." }
            val docRef = db.collection("users").document(uid).collection("voiceSessions").document()
            path = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "modelId" to modelId.trim().ifBlank { "gemini-3.8-live" }.take(60),
                "voiceName" to voiceName.trim().ifBlank { "Aoede" }.take(40),
                "systemInstruction" to systemInstruction.trim().take(1000),
                "transcript" to safeTranscript,
                "durationSeconds" to durationSeconds.coerceIn(0L, 86400L),
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteVoiceSession(userId: String, voiceSessionId: String): Result<Unit> {
        val path = "users/$userId/voiceSessions/$voiceSessionId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(voiceSessionId.isNotBlank()) { "Voice session ID cannot be blank." }
            db.collection("users").document(uid).collection("voiceSessions")
                .document(voiceSessionId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeTranscriptions(userId: String): Flow<List<AudioTranscription>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/transcriptions"
        emitAll(
            db.collection("users").document(uid).collection("transcriptions")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AudioTranscription::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun saveTranscription(
        userId: String,
        title: String,
        modelId: String,
        sourceType: String,
        transcriptText: String,
        durationSeconds: Long
    ): Result<Unit> {
        var path = "users/$userId/transcriptions"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val safeTranscript = transcriptText.trim().take(30000)
            require(safeTranscript.isNotEmpty()) { "Transcript text cannot be empty." }
            val safeSource = if (sourceType == "file") "file" else "microphone"
            val docRef = db.collection("users").document(uid).collection("transcriptions").document()
            path = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "title" to title.trim().ifBlank { "Audio Note" }.take(120),
                "modelId" to modelId.trim().ifBlank { "gemini-3.5-transcribe" }.take(60),
                "sourceType" to safeSource,
                "transcriptText" to safeTranscript,
                "durationSeconds" to durationSeconds.coerceIn(0L, 86400L),
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTranscription(userId: String, transcriptionId: String): Result<Unit> {
        val path = "users/$userId/transcriptions/$transcriptionId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(transcriptionId.isNotBlank()) { "Transcription ID cannot be blank." }
            db.collection("users").document(uid).collection("transcriptions")
                .document(transcriptionId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMusicTracks(userId: String): Flow<List<MusicTrack>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/musicTracks"
        emitAll(
            db.collection("users").document(uid).collection("musicTracks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        MusicTrack::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun saveMusicTrack(
        userId: String,
        title: String,
        prompt: String,
        modelId: String,
        durationLabel: String,
        status: String,
        localFileName: String? = null,
        errorMessage: String? = null
    ): Result<Unit> {
        var path = "users/$userId/musicTracks"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val safePrompt = prompt.trim().take(1000)
            require(safePrompt.isNotEmpty()) { "Music prompt cannot be empty." }
            val safeModel = if (modelId == "lyria-3-pro-preview") "lyria-3-pro-preview" else "lyria-3-clip-preview"
            val safeDuration = if (durationLabel == "Full Track") "Full Track" else "30s Clip"
            val safeStatus = if (status == "completed") "completed" else "failed"

            val docRef = db.collection("users").document(uid).collection("musicTracks").document()
            path = docRef.path

            val rawMap = mapOf(
                "userId" to uid,
                "title" to title.trim().ifBlank { "Lyria Composition" }.take(120),
                "prompt" to safePrompt,
                "modelId" to safeModel,
                "durationLabel" to safeDuration,
                "status" to safeStatus,
                "localFileName" to localFileName?.trim()?.takeIf { it.isNotEmpty() }?.take(200),
                "errorMessage" to errorMessage?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                "createdAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            val payload = rawMap.filterValues { it != null } as Map<String, Any>
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMusicTrack(userId: String, trackId: String): Result<Unit> {
        val path = "users/$userId/musicTracks/$trackId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(trackId.isNotBlank()) { "Track ID cannot be blank." }
            db.collection("users").document(uid).collection("musicTracks")
                .document(trackId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
