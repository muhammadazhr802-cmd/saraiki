@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.example.ui.chat

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.ai.StudioAiService
import com.example.data.model.ChatMessage
import com.example.data.model.ChatModelOption
import com.example.data.model.ChatPersonaPreset
import com.example.data.model.ChatSession
import com.example.data.repository.StudioFirestoreRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "ChatViewModel"
private const val STOP_TIMEOUT_MS = 5000L

class ChatViewModel(
    private val repository: StudioFirestoreRepository,
    private val aiService: StudioAiService,
    private val currentUserId: String
) : ViewModel() {

    val sessionsState: StateFlow<UiState<List<ChatSession>>> =
        repository.observeChatSessions(currentUserId)
            .map<List<ChatSession>, UiState<List<ChatSession>>> { sessions ->
                if (_selectedSessionId.value == null && sessions.isNotEmpty()) {
                    _selectedSessionId.value = sessions.first().id
                }
                UiState.Success(sessions)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing chat sessions", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load chat sessions"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        _selectedSessionId
            .flatMapLatest { sessionId ->
                if (sessionId.isNullOrBlank()) {
                    flowOf<UiState<List<ChatMessage>>>(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(currentUserId, sessionId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing chat messages", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load messages"))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(emptyList())
            )

    private val _draftModel = MutableStateFlow(ChatModelOption.HYDROGEN)
    val draftModel: StateFlow<ChatModelOption> = _draftModel.asStateFlow()

    private val _draftPersona = MutableStateFlow(ChatPersonaPreset.STUDIO_PRODUCER)
    val draftPersona: StateFlow<ChatPersonaPreset> = _draftPersona.asStateFlow()

    private val _draftSystemInstruction = MutableStateFlow(ChatPersonaPreset.STUDIO_PRODUCER.systemInstruction)
    val draftSystemInstruction: StateFlow<String> = _draftSystemInstruction.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    fun selectSession(session: ChatSession) {
        _selectedSessionId.value = session.id
        _draftModel.value = ChatModelOption.fromId(session.modelId)
        _draftPersona.value = ChatPersonaPreset.fromName(session.personaName)
        _draftSystemInstruction.value = session.systemInstruction
        _chatError.value = null
    }

    fun startNewSessionDraft() {
        _selectedSessionId.value = null
        _streamingReply.value = null
        _chatError.value = null
    }

    fun createNewSession(
        title: String,
        model: ChatModelOption,
        persona: ChatPersonaPreset,
        systemInstruction: String
    ) {
        viewModelScope.launch {
            _chatError.value = null
            _draftModel.value = model
            _draftPersona.value = persona
            _draftSystemInstruction.value = systemInstruction
            val result = repository.createChatSession(
                userId = currentUserId,
                title = title.ifBlank { "${persona.displayName} Chat" },
                modelId = model.modelId,
                personaName = persona.displayName,
                systemInstruction = systemInstruction
            )
            result.onSuccess { newId ->
                _selectedSessionId.value = newId
            }.onFailure { err ->
                _chatError.value = err.localizedMessage ?: "Failed to create chat session."
            }
        }
    }

    fun updateModelAndRole(
        activeSession: ChatSession?,
        title: String,
        model: ChatModelOption,
        persona: ChatPersonaPreset,
        systemInstruction: String
    ) {
        _draftModel.value = model
        _draftPersona.value = persona
        _draftSystemInstruction.value = systemInstruction
        if (activeSession != null) {
            viewModelScope.launch {
                val res = repository.updateChatSessionConfig(
                    userId = currentUserId,
                    sessionId = activeSession.id,
                    title = title.ifBlank { activeSession.title },
                    modelId = model.modelId,
                    personaName = persona.displayName,
                    systemInstruction = systemInstruction
                )
                res.onFailure { err ->
                    _chatError.value = err.localizedMessage ?: "Failed to update chat settings."
                }
            }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val res = repository.deleteChatSession(currentUserId, sessionId)
            res.onSuccess {
                if (_selectedSessionId.value == sessionId) {
                    _selectedSessionId.value = null
                }
            }.onFailure { err ->
                _chatError.value = err.localizedMessage ?: "Failed to delete session."
            }
        }
    }

    fun sendMessage(
        userText: String,
        activeSession: ChatSession?,
        currentHistory: List<ChatMessage>
    ) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty() || _isSending.value) return

        viewModelScope.launch {
            _isSending.value = true
            _chatError.value = null
            _streamingReply.value = ""

            try {
                val modelId = activeSession?.modelId ?: _draftModel.value.modelId
                val systemInstruction = activeSession?.systemInstruction ?: _draftSystemInstruction.value
                val personaName = activeSession?.personaName ?: _draftPersona.value.displayName

                val sessionId = if (activeSession != null) {
                    activeSession.id
                } else {
                    val autoTitle = trimmed.replace('\n', ' ').take(44)
                    val createResult = repository.createChatSession(
                        userId = currentUserId,
                        title = autoTitle,
                        modelId = modelId,
                        personaName = personaName,
                        systemInstruction = systemInstruction
                    )
                    createResult.getOrElse { err ->
                        throw err
                    }.also { newId ->
                        _selectedSessionId.value = newId
                    }
                }

                val currentCount = currentHistory.size.toLong()
                repository.addChatMessage(
                    userId = currentUserId,
                    sessionId = sessionId,
                    role = "user",
                    text = trimmed,
                    modelId = modelId,
                    updatedMessageCount = currentCount + 1L
                ).getOrThrow()

                var finalReply = ""
                aiService.streamChatReply(
                    modelName = modelId,
                    systemInstruction = systemInstruction,
                    history = currentHistory,
                    userMessage = trimmed
                ).collect { partial ->
                    finalReply = partial
                    _streamingReply.value = partial
                }

                if (finalReply.isNotBlank()) {
                    repository.addChatMessage(
                        userId = currentUserId,
                        sessionId = sessionId,
                        role = "model",
                        text = finalReply,
                        modelId = modelId,
                        updatedMessageCount = currentCount + 2L
                    ).getOrThrow()
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat request timed out", e)
                _chatError.value = "Response timed out after 60 seconds. Try a faster model or shorter prompt."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat turn failed", e)
                _chatError.value = e.localizedMessage ?: "Failed to generate response."
            } finally {
                _streamingReply.value = null
                _isSending.value = false
            }
        }
    }

    fun clearError() {
        _chatError.value = null
    }
}
