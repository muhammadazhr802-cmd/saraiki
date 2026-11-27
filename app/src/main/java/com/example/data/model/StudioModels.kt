package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val preferredChatModel: String = ChatModelOption.HYDROGEN.modelId,
    val preferredVoice: String = LiveVoiceOption.AOEDE.voiceName,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val modelId: String = ChatModelOption.HYDROGEN.modelId,
    val personaName: String = ChatPersonaPreset.STUDIO_PRODUCER.displayName,
    val systemInstruction: String = ChatPersonaPreset.STUDIO_PRODUCER.systemInstruction,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val role: String = "user",
    val text: String = "",
    val modelId: String = ChatModelOption.HYDROGEN.modelId,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VoiceSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val modelId: String = LiveModelOption.GEMINI_3_8_LIVE.modelId,
    val voiceName: String = LiveVoiceOption.AOEDE.voiceName,
    val systemInstruction: String = "",
    val transcript: String = "",
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AudioTranscription(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val modelId: String = TranscribeModelOption.GEMINI_3_5_TRANSCRIBE.modelId,
    val sourceType: String = "microphone",
    val transcriptText: String = "",
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MusicTrack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val prompt: String = "",
    val modelId: String = LyriaModelOption.CLIP_30S.modelId,
    val durationLabel: String = LyriaModelOption.CLIP_30S.durationLabel,
    val status: String = "completed",
    val localFileName: String? = null,
    val errorMessage: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class ChatModelOption(
    val modelId: String,
    val label: String,
    val badge: String,
    val description: String
) {
    HYDROGEN(
        modelId = "gemini-4-hydrogen",
        label = "Gemini 4 Hydrogen",
        badge = "General",
        description = "Balanced intelligence for everyday creative and studio tasks"
    ),
    CARBON(
        modelId = "gemini-4-carbon",
        label = "Gemini 4 Carbon",
        badge = "Deep Reasoning",
        description = "Extended analytical reasoning for complex problem solving"
    ),
    NEON(
        modelId = "gemini-4-neon",
        label = "Gemini 4 Neon",
        badge = "Complex Interactive",
        description = "High-capability interactive assistant for rich multi-step workflows"
    ),
    FLASH_LITE(
        modelId = "gemini-3.1-flash-lite",
        label = "Gemini 3.1 Flash-Lite",
        badge = "Fast",
        description = "Ultra-low latency responses for rapid iteration"
    ),
    FLASH_38(
        modelId = "gemini-3.8-flash",
        label = "Gemini 3.8 Flash",
        badge = "Firebase Standard",
        description = "Standard Firebase AI Logic multimodal model"
    );

    companion object {
        fun fromId(id: String): ChatModelOption =
            entries.firstOrNull { it.modelId == id } ?: HYDROGEN
    }
}

enum class ChatPersonaPreset(
    val displayName: String,
    val systemInstruction: String
) {
    STUDIO_PRODUCER(
        displayName = "Acoustic Producer",
        systemInstruction = "You are an experienced music producer and acoustic engineer. Give actionable, concise studio advice on arrangement, vocal clarity, synthesis, and mixing."
    ),
    DEEP_ANALYST(
        displayName = "Research Analyst",
        systemInstruction = "You are a rigorous systems analyst. Break complex questions into clear steps, cite edge cases, and verify assumptions explicitly."
    ),
    CREATIVE_LYRICIST(
        displayName = "Songwriter & Lyricist",
        systemInstruction = "You are a poetic songwriter and vocal arranger. Craft vivid lyrics, rhythmic phrasing, and harmonic mood suggestions."
    ),
    CODE_ARCHITECT(
        displayName = "Code Architect",
        systemInstruction = "You are a senior software architect. Provide clean, idiomatic code examples and crisp explanations without fluff."
    ),
    CUSTOM(
        displayName = "Custom Role",
        systemInstruction = "You are a helpful, precise assistant tailored to the user's custom studio instructions."
    );

    companion object {
        fun fromName(name: String): ChatPersonaPreset =
            entries.firstOrNull { it.displayName == name } ?: STUDIO_PRODUCER
    }
}

enum class LiveModelOption(
    val modelId: String,
    val label: String,
    val description: String
) {
    GEMINI_3_8_LIVE(
        modelId = "gemini-3.8-live",
        label = "gemini-3.8-live",
        description = "Requested Live API real-time conversational voice model"
    ),
    GEMINI_3_1_LIVE(
        modelId = "gemini-3.1-flash-live-preview",
        label = "gemini-3.1-flash-live-preview",
        description = "Firebase AI Logic preview Live API native audio model"
    );

    companion object {
        fun fromId(id: String): LiveModelOption =
            entries.firstOrNull { it.modelId == id } ?: GEMINI_3_8_LIVE
    }
}

enum class LiveVoiceOption(val voiceName: String, val tone: String) {
    AOEDE("Aoede", "Breezy"),
    FENRIR("Fenrir", "Excitable"),
    PUCK("Puck", "Upbeat"),
    KORE("Kore", "Firm"),
    CHARON("Charon", "Informative"),
    ZEPHYR("Zephyr", "Bright");

    companion object {
        fun fromName(name: String): LiveVoiceOption =
            entries.firstOrNull { it.voiceName == name } ?: AOEDE
    }
}

enum class TranscribeModelOption(
    val modelId: String,
    val label: String,
    val description: String
) {
    GEMINI_3_5_TRANSCRIBE(
        modelId = "gemini-3.5-transcribe",
        label = "gemini-3.5-transcribe",
        description = "Dedicated Gemini speech transcription model"
    ),
    GEMINI_3_8_FLASH(
        modelId = "gemini-3.8-flash",
        label = "gemini-3.8-flash",
        description = "Multimodal Firebase AI Logic audio analysis model"
    );

    companion object {
        fun fromId(id: String): TranscribeModelOption =
            entries.firstOrNull { it.modelId == id } ?: GEMINI_3_5_TRANSCRIBE
    }
}

enum class LyriaModelOption(
    val modelId: String,
    val label: String,
    val durationLabel: String,
    val description: String
) {
    CLIP_30S(
        modelId = "lyria-3-clip-preview",
        label = "Lyria 3 Clip",
        durationLabel = "30s Clip",
        description = "Short musical clips up to 30 seconds"
    ),
    PRO_FULL(
        modelId = "lyria-3-pro-preview",
        label = "Lyria 3 Pro",
        durationLabel = "Full Track",
        description = "Full-length musical track compositions"
    );

    companion object {
        fun fromId(id: String): LyriaModelOption =
            entries.firstOrNull { it.modelId == id } ?: CLIP_30S
    }
}
