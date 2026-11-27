package com.example.ui.transcribe

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.ai.StudioAiService
import com.example.data.model.AudioTranscription
import com.example.data.model.TranscribeModelOption
import com.example.data.repository.StudioFirestoreRepository
import com.example.media.AudioPlayerHelper
import com.example.media.AudioRecorderHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "TranscribeViewModel"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface TranscriptionStatus {
    data object Idle : TranscriptionStatus
    data object Transcribing : TranscriptionStatus
    data class Streaming(val text: String) : TranscriptionStatus
    data class Ready(val text: String) : TranscriptionStatus
    data class Error(val message: String) : TranscriptionStatus
}

class TranscribeViewModel(
    private val repository: StudioFirestoreRepository,
    private val aiService: StudioAiService,
    private val recorderHelper: AudioRecorderHelper,
    private val playerHelper: AudioPlayerHelper,
    private val currentUserId: String
) : ViewModel() {

    val historyState: StateFlow<UiState<List<AudioTranscription>>> =
        repository.observeTranscriptions(currentUserId)
            .map<List<AudioTranscription>, UiState<List<AudioTranscription>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing transcriptions", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load transcriptions"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _selectedModel = MutableStateFlow(TranscribeModelOption.GEMINI_3_5_TRANSCRIBE)
    val selectedModel: StateFlow<TranscribeModelOption> = _selectedModel.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingSeconds = MutableStateFlow(0L)
    val recordingSeconds: StateFlow<Long> = _recordingSeconds.asStateFlow()

    private val _amplitudes = MutableStateFlow<List<Float>>(List(28) { 0.12f })
    val amplitudes: StateFlow<List<Float>> = _amplitudes.asStateFlow()

    private val _recordedFile = MutableStateFlow<File?>(null)
    val recordedFile: StateFlow<File?> = _recordedFile.asStateFlow()

    private val _isPlayingPreview = MutableStateFlow(false)
    val isPlayingPreview: StateFlow<Boolean> = _isPlayingPreview.asStateFlow()

    private val _transcriptionStatus = MutableStateFlow<TranscriptionStatus>(TranscriptionStatus.Idle)
    val transcriptionStatus: StateFlow<TranscriptionStatus> = _transcriptionStatus.asStateFlow()

    private val _lastSourceType = MutableStateFlow("microphone")
    val lastSourceType: StateFlow<String> = _lastSourceType.asStateFlow()

    private val _statusNotice = MutableStateFlow<String?>(null)
    val statusNotice: StateFlow<String?> = _statusNotice.asStateFlow()

    private var meterJob: Job? = null

    fun selectModel(option: TranscribeModelOption) {
        _selectedModel.value = option
    }

    fun startMicrophoneRecording(hasPermission: Boolean) {
        if (!hasPermission) {
            _transcriptionStatus.value = TranscriptionStatus.Error(
                "Microphone permission is required to record audio."
            )
            return
        }
        if (_isRecording.value) return

        playerHelper.stop()
        _isPlayingPreview.value = false
        _statusNotice.value = null
        _transcriptionStatus.value = TranscriptionStatus.Idle

        try {
            recorderHelper.startRecording()
            _recordedFile.value = null
            _recordingSeconds.value = 0L
            _isRecording.value = true
            _lastSourceType.value = "microphone"
            startMetering()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaRecorder", e)
            _isRecording.value = false
            _transcriptionStatus.value = TranscriptionStatus.Error(
                e.localizedMessage ?: "Unable to access microphone."
            )
        }
    }

    fun stopMicrophoneRecordingAndTranscribe() {
        if (!_isRecording.value) return
        meterJob?.cancel()
        meterJob = null
        _isRecording.value = false

        val file = recorderHelper.stopRecording()
        if (file == null) {
            _transcriptionStatus.value = TranscriptionStatus.Error(
                "Recorded audio was empty. Please speak closer to the microphone and try again."
            )
            return
        }
        _recordedFile.value = file
        transcribeFile(file, "audio/mp4", "microphone")
    }

    fun togglePreviewPlayback() {
        val file = _recordedFile.value ?: return
        if (_isPlayingPreview.value) {
            playerHelper.stop()
            _isPlayingPreview.value = false
        } else {
            _isPlayingPreview.value = true
            playerHelper.playFile(
                file = file,
                onCompletion = { _isPlayingPreview.value = false },
                onError = { msg ->
                    _isPlayingPreview.value = false
                    _statusNotice.value = msg
                }
            )
        }
    }

    fun transcribePickedUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _transcriptionStatus.value = TranscriptionStatus.Transcribing
            _lastSourceType.value = "file"
            _statusNotice.value = null
            try {
                val (bytes, mimeType) = withContext(Dispatchers.IO) {
                    val mime = context.contentResolver.getType(uri) ?: "audio/mpeg"
                    val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not open selected audio file.")
                    data to mime
                }
                runTranscription(bytes, mimeType)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read audio file URI", e)
                _transcriptionStatus.value = TranscriptionStatus.Error(
                    e.localizedMessage ?: "Failed to read selected audio file."
                )
            }
        }
    }

    fun retryLastRecordingTranscription() {
        val file = _recordedFile.value ?: return
        transcribeFile(file, "audio/mp4", "microphone")
    }

    private fun transcribeFile(file: File, mimeType: String, sourceType: String) {
        viewModelScope.launch {
            _transcriptionStatus.value = TranscriptionStatus.Transcribing
            _lastSourceType.value = sourceType
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                runTranscription(bytes, mimeType)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed reading recorded file", e)
                _transcriptionStatus.value = TranscriptionStatus.Error(
                    e.localizedMessage ?: "Failed to read recorded audio."
                )
            }
        }
    }

    private suspend fun runTranscription(bytes: ByteArray, mimeType: String) {
        val modelName = _selectedModel.value.modelId
        val prompt = "Transcribe all speech in this audio recording verbatim with accurate punctuation. If multiple speakers are audible, label speaker turns clearly."
        var finalOutput = ""
        try {
            aiService.transcribeAudioStream(
                modelName = modelName,
                audioBytes = bytes,
                mimeType = mimeType,
                prompt = prompt
            ).collect { partial ->
                finalOutput = partial
                _transcriptionStatus.value = TranscriptionStatus.Streaming(partial)
            }
            _transcriptionStatus.value = TranscriptionStatus.Ready(finalOutput)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Audio transcription timed out", e)
            _transcriptionStatus.value = TranscriptionStatus.Error(
                "Transcription timed out after 60 seconds."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Transcription failed on $modelName", e)
            _transcriptionStatus.value = TranscriptionStatus.Error(
                e.localizedMessage ?: "Transcription failed with $modelName."
            )
        }
    }

    fun saveTranscriptionToFirestore(title: String, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val res = repository.saveTranscription(
                userId = currentUserId,
                title = title.ifBlank { "Recording ${System.currentTimeMillis() % 10000}" },
                modelId = _selectedModel.value.modelId,
                sourceType = _lastSourceType.value,
                transcriptText = text,
                durationSeconds = _recordingSeconds.value
            )
            res.onSuccess {
                _statusNotice.value = "Transcription saved to Firestore."
            }.onFailure { err ->
                _statusNotice.value = err.localizedMessage ?: "Failed to save transcription."
            }
        }
    }

    fun deleteTranscription(id: String) {
        viewModelScope.launch {
            repository.deleteTranscription(currentUserId, id)
                .onFailure { err ->
                    _statusNotice.value = err.localizedMessage ?: "Failed to delete transcription."
                }
        }
    }

    fun clearNotice() {
        _statusNotice.value = null
    }

    private fun startMetering() {
        meterJob?.cancel()
        meterJob = viewModelScope.launch {
            var ticks = 0
            while (isActive && _isRecording.value) {
                val amp = recorderHelper.getNormalizedAmplitude()
                val updated = _amplitudes.value.drop(1) + amp
                _amplitudes.value = updated
                delay(100L)
                ticks++
                if (ticks % 10 == 0) {
                    _recordingSeconds.value += 1L
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        meterJob?.cancel()
        recorderHelper.stopRecordingQuietly()
        playerHelper.stop()
    }
}
