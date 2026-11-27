@file:OptIn(com.google.firebase.ai.type.PublicPreviewAPI::class)

package com.example.ui.voice

import android.annotation.SuppressLint
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.ai.StudioAiService
import com.example.data.model.LiveModelOption
import com.example.data.model.LiveVoiceOption
import com.example.data.model.VoiceSession
import com.example.data.repository.StudioFirestoreRepository
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.Transcription
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "LiveVoiceViewModel"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface LiveConnectionState {
    data object Idle : LiveConnectionState
    data object Connecting : LiveConnectionState
    data object Active : LiveConnectionState
    data class Error(val message: String) : LiveConnectionState
}

data class LiveTranscriptLine(
    val speaker: String,
    val text: String
)

class LiveVoiceViewModel(
    private val repository: StudioFirestoreRepository,
    private val aiService: StudioAiService,
    private val currentUserId: String
) : ViewModel() {

    val historyState: StateFlow<UiState<List<VoiceSession>>> =
        repository.observeVoiceSessions(currentUserId)
            .map<List<VoiceSession>, UiState<List<VoiceSession>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing voice history", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load voice sessions"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _connectionState = MutableStateFlow<LiveConnectionState>(LiveConnectionState.Idle)
    val connectionState: StateFlow<LiveConnectionState> = _connectionState.asStateFlow()

    private val _selectedModel = MutableStateFlow(LiveModelOption.GEMINI_3_8_LIVE)
    val selectedModel: StateFlow<LiveModelOption> = _selectedModel.asStateFlow()

    private val _selectedVoice = MutableStateFlow(LiveVoiceOption.AOEDE)
    val selectedVoice: StateFlow<LiveVoiceOption> = _selectedVoice.asStateFlow()

    private val _systemInstruction = MutableStateFlow(
        "You are Sonora, a warm, articulate real-time studio companion. Keep spoken answers crisp, engaging, and natural."
    )
    val systemInstruction: StateFlow<String> = _systemInstruction.asStateFlow()

    private val _transcriptLines = MutableStateFlow<List<LiveTranscriptLine>>(emptyList())
    val transcriptLines: StateFlow<List<LiveTranscriptLine>> = _transcriptLines.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0L)
    val elapsedSeconds: StateFlow<Long> = _elapsedSeconds.asStateFlow()

    private val _saveFeedback = MutableStateFlow<String?>(null)
    val saveFeedback: StateFlow<String?> = _saveFeedback.asStateFlow()

    private var activeLiveSession: LiveSession? = null
    private var timerJob: Job? = null

    fun setModel(option: LiveModelOption) {
        if (_connectionState.value !is LiveConnectionState.Active) {
            _selectedModel.value = option
        }
    }

    fun setVoice(option: LiveVoiceOption) {
        if (_connectionState.value !is LiveConnectionState.Active) {
            _selectedVoice.value = option
        }
    }

    fun setSystemInstruction(text: String) {
        _systemInstruction.value = text.take(1000)
    }

    @SuppressLint("MissingPermission")
    fun startLiveConversation(hasMicPermission: Boolean) {
        if (!hasMicPermission) {
            _connectionState.value = LiveConnectionState.Error(
                "Microphone permission is required to start a live voice conversation."
            )
            return
        }
        if (_connectionState.value is LiveConnectionState.Connecting ||
            _connectionState.value is LiveConnectionState.Active
        ) {
            return
        }

        viewModelScope.launch {
            _connectionState.value = LiveConnectionState.Connecting
            _saveFeedback.value = null
            _transcriptLines.value = emptyList()
            _elapsedSeconds.value = 0L

            try {
                val session = aiService.connectLiveVoiceSession(
                    modelName = _selectedModel.value.modelId,
                    voiceName = _selectedVoice.value.voiceName,
                    systemInstruction = _systemInstruction.value
                )
                activeLiveSession = session
                session.startAudioConversation(
                    functionCallHandler = null,
                    transcriptHandler = ::handleLiveTranscription
                )
                _connectionState.value = LiveConnectionState.Active
                startTimer()
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Live API connection timed out", e)
                cleanupSession()
                _connectionState.value = LiveConnectionState.Error(
                    "Live voice connection timed out after 60 seconds."
                )
            } catch (e: CancellationException) {
                cleanupSession()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start Live API conversation", e)
                cleanupSession()
                _connectionState.value = LiveConnectionState.Error(
                    e.localizedMessage ?: "Failed to connect to Live API (${_selectedModel.value.modelId})."
                )
            }
        }
    }

    private fun handleLiveTranscription(input: Transcription?, output: Transcription?) {
        input?.text?.takeIf { it.isNotBlank() }?.let { chunk ->
            appendTranscript("You", chunk)
        }
        output?.text?.takeIf { it.isNotBlank() }?.let { chunk ->
            appendTranscript("Gemini", chunk)
        }
    }

    private fun appendTranscript(speaker: String, chunk: String) {
        val current = _transcriptLines.value.toMutableList()
        val last = current.lastOrNull()
        if (last != null && last.speaker == speaker) {
            val separator = if (last.text.endsWith(" ") || chunk.startsWith(" ")) "" else " "
            current[current.lastIndex] = last.copy(text = (last.text + separator + chunk).trim())
        } else {
            current.add(LiveTranscriptLine(speaker = speaker, text = chunk.trim()))
        }
        _transcriptLines.value = current
    }

    fun sendTextNudge(text: String) {
        val trimmed = text.trim()
        val session = activeLiveSession ?: return
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            try {
                appendTranscript("You", trimmed)
                session.send(
                    content = content("user") { text(trimmed) },
                    turnComplete = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send text nudge to Live session", e)
                _saveFeedback.value = e.localizedMessage ?: "Failed to send message to live session."
            }
        }
    }

    fun stopLiveConversation(saveToCloud: Boolean = true) {
        val duration = _elapsedSeconds.value
        val lines = _transcriptLines.value
        val modelId = _selectedModel.value.modelId
        val voiceName = _selectedVoice.value.voiceName
        val instruction = _systemInstruction.value

        viewModelScope.launch {
            cleanupSession()
            _connectionState.value = LiveConnectionState.Idle

            if (saveToCloud && lines.isNotEmpty()) {
                val combined = lines.joinToString("\n") { "${it.speaker}: ${it.text}" }
                val res = repository.saveVoiceSession(
                    userId = currentUserId,
                    modelId = modelId,
                    voiceName = voiceName,
                    systemInstruction = instruction,
                    transcript = combined,
                    durationSeconds = duration
                )
                res.onSuccess {
                    _saveFeedback.value = "Voice conversation saved to Firestore."
                }.onFailure { err ->
                    _saveFeedback.value = err.localizedMessage ?: "Could not save voice log."
                }
            }
        }
    }

    fun deleteVoiceSession(sessionId: String) {
        viewModelScope.launch {
            repository.deleteVoiceSession(currentUserId, sessionId)
                .onFailure { err ->
                    _saveFeedback.value = err.localizedMessage ?: "Failed to delete voice log."
                }
        }
    }

    fun clearFeedback() {
        _saveFeedback.value = null
        if (_connectionState.value is LiveConnectionState.Error) {
            _connectionState.value = LiveConnectionState.Idle
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                _elapsedSeconds.value += 1L
            }
        }
    }

    private suspend fun cleanupSession() {
        timerJob?.cancel()
        timerJob = null
        val session = activeLiveSession
        activeLiveSession = null
        if (session != null) {
            try {
                session.stopAudioConversation()
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping Live audio conversation", e)
            }
            try {
                session.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing LiveSession", e)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        val session = activeLiveSession
        activeLiveSession = null
        if (session != null) {
            try {
                session.stopAudioConversation()
            } catch (_: Exception) {
            }
        }
    }
}
