package com.example.ui.music

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.ai.StudioAiService
import com.example.data.model.LyriaModelOption
import com.example.data.model.MusicTrack
import com.example.data.repository.StudioFirestoreRepository
import com.example.media.AudioPlayerHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "MusicViewModel"
private const val STOP_TIMEOUT_MS = 5000L

class MusicViewModel(
    private val repository: StudioFirestoreRepository,
    private val aiService: StudioAiService,
    private val playerHelper: AudioPlayerHelper,
    private val cacheDir: File,
    private val currentUserId: String
) : ViewModel() {

    val tracksState: StateFlow<UiState<List<MusicTrack>>> =
        repository.observeMusicTracks(currentUserId)
            .map<List<MusicTrack>, UiState<List<MusicTrack>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing music tracks", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load music library"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _selectedModel = MutableStateFlow(LyriaModelOption.CLIP_30S)
    val selectedModel: StateFlow<LyriaModelOption> = _selectedModel.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _musicError = MutableStateFlow<String?>(null)
    val musicError: StateFlow<String?> = _musicError.asStateFlow()

    private val _playingTrackId = MutableStateFlow<String?>(null)
    val playingTrackId: StateFlow<String?> = _playingTrackId.asStateFlow()

    fun selectModel(option: LyriaModelOption) {
        _selectedModel.value = option
    }

    fun generateMusic(title: String, prompt: String) {
        val trimmedPrompt = prompt.trim()
        if (trimmedPrompt.isEmpty() || _isGenerating.value) return

        viewModelScope.launch {
            _isGenerating.value = true
            _musicError.value = null
            val model = _selectedModel.value
            val trackTitle = title.trim().ifBlank {
                trimmedPrompt.take(40)
            }

            try {
                val audioResult = aiService.generateMusic(
                    modelName = model.modelId,
                    prompt = trimmedPrompt
                )
                val fileName = "lyria_${System.currentTimeMillis()}.${audioResult.fileExtension}"
                val outFile = File(cacheDir, fileName)
                withContext(Dispatchers.IO) {
                    outFile.writeBytes(audioResult.bytes)
                }

                repository.saveMusicTrack(
                    userId = currentUserId,
                    title = trackTitle,
                    prompt = trimmedPrompt,
                    modelId = model.modelId,
                    durationLabel = model.durationLabel,
                    status = "completed",
                    localFileName = fileName,
                    errorMessage = null
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Lyria generation timed out", e)
                val msg = "Music generation timed out after 60 seconds."
                _musicError.value = msg
                repository.saveMusicTrack(
                    userId = currentUserId,
                    title = trackTitle,
                    prompt = trimmedPrompt,
                    modelId = model.modelId,
                    durationLabel = model.durationLabel,
                    status = "failed",
                    errorMessage = msg
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Lyria generation failed", e)
                val rawMessage = e.localizedMessage ?: "Music generation failed."
                val msg = "$rawMessage (Note: Firebase AI Logic client SDKs currently have limited support for Lyria models; verify project model availability.)"
                _musicError.value = msg
                repository.saveMusicTrack(
                    userId = currentUserId,
                    title = trackTitle,
                    prompt = trimmedPrompt,
                    modelId = model.modelId,
                    durationLabel = model.durationLabel,
                    status = "failed",
                    errorMessage = rawMessage.take(480)
                )
            } finally {
                _isGenerating.value = false
            }
        }
    }

    fun togglePlayTrack(track: MusicTrack) {
        val fileName = track.localFileName
        if (fileName.isNullOrBlank()) {
            _musicError.value = "No local audio file is cached on this device for '${track.title}'."
            return
        }
        val file = File(cacheDir, fileName)
        if (!file.exists()) {
            _musicError.value = "Cached audio file '${fileName}' is no longer on this device."
            return
        }
        if (_playingTrackId.value == track.id) {
            playerHelper.stop()
            _playingTrackId.value = null
        } else {
            _playingTrackId.value = track.id
            playerHelper.playFile(
                file = file,
                onCompletion = { _playingTrackId.value = null },
                onError = { err ->
                    _playingTrackId.value = null
                    _musicError.value = err
                }
            )
        }
    }

    fun deleteTrack(track: MusicTrack) {
        if (_playingTrackId.value == track.id) {
            playerHelper.stop()
            _playingTrackId.value = null
        }
        viewModelScope.launch {
            track.localFileName?.let { name ->
                withContext(Dispatchers.IO) {
                    File(cacheDir, name).delete()
                }
            }
            repository.deleteMusicTrack(currentUserId, track.id)
                .onFailure { err ->
                    _musicError.value = err.localizedMessage ?: "Failed to delete track."
                }
        }
    }

    fun clearError() {
        _musicError.value = null
    }

    override fun onCleared() {
        super.onCleared()
        playerHelper.stop()
    }
}
