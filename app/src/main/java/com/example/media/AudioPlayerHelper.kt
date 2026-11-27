package com.example.media

import android.media.MediaPlayer
import android.util.Log
import java.io.File

private const val TAG = "AudioPlayerHelper"

class AudioPlayerHelper {
    private var mediaPlayer: MediaPlayer? = null
    private var currentPath: String? = null

    fun playFile(
        file: File,
        onCompletion: () -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        try {
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    currentPath = null
                    onCompletion()
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error: what=$what extra=$extra")
                    currentPath = null
                    onError("Unable to play audio (code $what).")
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
            currentPath = file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaPlayer", e)
            currentPath = null
            onError(e.localizedMessage ?: "Audio playback failed.")
        }
    }

    fun isPlayingPath(path: String): Boolean {
        return currentPath == path && (mediaPlayer?.isPlaying == true)
    }

    fun stop() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
            currentPath = null
        }
    }
}
