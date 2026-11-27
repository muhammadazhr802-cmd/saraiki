package com.example.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.model.ChatModelOption
import com.example.data.model.LiveVoiceOption
import com.example.data.model.UserProfile
import com.example.data.repository.StudioFirestoreRepository
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "StudioProfileVM"
private const val STOP_TIMEOUT_MS = 5000L

class StudioProfileViewModel(
    private val repository: StudioFirestoreRepository,
    private val currentUserId: String
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile?>> =
        repository.observeUserProfile(currentUserId)
            .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing user profile", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load profile"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun syncUserProfile(user: FirebaseUser) {
        viewModelScope.launch {
            repository.ensureUserProfile(user)
                .onFailure { err ->
                    _notice.value = err.localizedMessage ?: "Failed to sync profile."
                }
        }
    }

    fun savePreferences(model: ChatModelOption, voice: LiveVoiceOption) {
        viewModelScope.launch {
            repository.updatePreferences(currentUserId, model.modelId, voice.voiceName)
                .onSuccess { _notice.value = "Preferences saved to Firestore." }
                .onFailure { err -> _notice.value = err.localizedMessage ?: "Failed to save preferences." }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }
}
