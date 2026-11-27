@file:OptIn(PublicPreviewAPI::class)

package com.example.data.ai

import android.util.Log
import com.example.data.model.ChatMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "StudioAiService"
private const val MAX_INLINE_AUDIO_BYTES = 18 * 1024 * 1024 // Keep safely under 20MB Firebase AI payload limit
private const val AI_TIMEOUT_MS = 60_000L

data class GeneratedAudioResult(
    val bytes: ByteArray,
    val mimeType: String,
    val fileExtension: String
)

class StudioAiService {
    private val aiBackend by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI())
    }

    fun streamChatReply(
        modelName: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userMessage: String
    ): Flow<String> = flow {
        val model = aiBackend.generativeModel(
            modelName = modelName,
            systemInstruction = if (systemInstruction.isNotBlank()) {
                content { text(systemInstruction) }
            } else {
                null
            }
        )
        val sdkHistory = history.map { msg ->
            content(role = if (msg.role == "model") "model" else "user") {
                text(msg.text)
            }
        }
        val chat = model.startChat(history = sdkHistory)
        val accumulated = StringBuilder()
        withTimeout(AI_TIMEOUT_MS) {
            chat.sendMessageStream(userMessage).collect { chunk ->
                val part = chunk.text.orEmpty()
                if (part.isNotEmpty()) {
                    accumulated.append(part)
                    emit(accumulated.toString())
                }
            }
        }
        if (accumulated.isBlank()) {
            throw IllegalStateException("Model returned an empty response.")
        }
    }

    fun transcribeAudioStream(
        modelName: String,
        audioBytes: ByteArray,
        mimeType: String,
        prompt: String
    ): Flow<String> = flow {
        require(audioBytes.isNotEmpty()) { "Audio recording is empty." }
        require(audioBytes.size <= MAX_INLINE_AUDIO_BYTES) {
            "Audio file exceeds the 20 MB inline payload limit (${audioBytes.size / (1024 * 1024)} MB)."
        }

        val model = aiBackend.generativeModel(modelName = modelName)
        val requestContent = content {
            inlineData(audioBytes, mimeType)
            text(prompt)
        }

        val accumulated = StringBuilder()
        withTimeout(AI_TIMEOUT_MS) {
            model.generateContentStream(requestContent).collect { chunk ->
                val part = chunk.text.orEmpty()
                if (part.isNotEmpty()) {
                    accumulated.append(part)
                    emit(accumulated.toString())
                }
            }
        }
        if (accumulated.isBlank()) {
            throw IllegalStateException("Transcription returned an empty result.")
        }
    }

    suspend fun connectLiveVoiceSession(
        modelName: String,
        voiceName: String,
        systemInstruction: String
    ): LiveSession {
        return withTimeout(AI_TIMEOUT_MS) {
            val liveModel = aiBackend.liveModel(
                modelName = modelName,
                generationConfig = liveGenerationConfig {
                    responseModality = ResponseModality.AUDIO
                    speechConfig = SpeechConfig(voice = Voice(voiceName))
                    inputAudioTranscription = AudioTranscriptionConfig()
                    outputAudioTranscription = AudioTranscriptionConfig()
                },
                systemInstruction = if (systemInstruction.isNotBlank()) {
                    content { text(systemInstruction) }
                } else {
                    null
                }
            )
            liveModel.connect()
        }
    }

    suspend fun generateMusic(
        modelName: String,
        prompt: String
    ): GeneratedAudioResult {
        return try {
            withTimeout(AI_TIMEOUT_MS) {
                val model = aiBackend.generativeModel(
                    modelName = modelName,
                    generationConfig = generationConfig {
                        responseModalities = listOf(ResponseModality.AUDIO)
                    }
                )
                val response = model.generateContent(prompt)
                val audioPart = response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.filterIsInstance<InlineDataPart>()
                    ?.firstOrNull()
                    ?: throw IllegalStateException(
                        "No audio output was returned by $modelName."
                    )

                val mime = audioPart.mimeType.lowercase()
                val raw = audioPart.inlineData
                if (mime.contains("pcm") || mime.contains("l16")) {
                    GeneratedAudioResult(
                        bytes = pcm16ToWav(raw, sampleRate = 24000, channels = 1),
                        mimeType = "audio/wav",
                        fileExtension = "wav"
                    )
                } else if (mime.contains("mpeg") || mime.contains("mp3")) {
                    GeneratedAudioResult(
                        bytes = raw,
                        mimeType = "audio/mpeg",
                        fileExtension = "mp3"
                    )
                } else {
                    GeneratedAudioResult(
                        bytes = raw,
                        mimeType = mime,
                        fileExtension = "wav"
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Lyria music generation failed for model=$modelName", e)
            throw e
        }
    }

    private fun pcm16ToWav(pcmData: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val byteRate = sampleRate * channels * 2
        val totalDataLen = pcmData.size + 36
        val out = ByteArrayOutputStream(pcmData.size + 44)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1) // AudioFormat PCM = 1
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * 2).toShort())
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmData.size)
        }
        out.write(header.array())
        out.write(pcmData)
        return out.toByteArray()
    }
}
