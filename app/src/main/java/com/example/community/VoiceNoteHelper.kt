package com.example.community

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import java.io.File

/**
 * Records short compressed AMR voice notes (kept compact to fit Firestore rules safely)
 * and plays received base64 voice notes inside the app.
 */
class VoiceNoteHelper(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var startedAtMs: Long = 0L
    private var player: MediaPlayer? = null

    fun startRecording(): Boolean {
        stopRecordingInternal()
        return runCatching {
            val file = File(context.cacheDir, "voice_note_${System.currentTimeMillis()}.3gp")
            currentFile = file
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
            rec.setAudioSamplingRate(8000)
            rec.setAudioEncodingBitRate(7950)
            rec.setMaxDuration(15_000)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            startedAtMs = System.currentTimeMillis()
            true
        }.getOrElse {
            stopRecordingInternal()
            false
        }
    }

    /**
     * Stops recording and returns Pair(base64AudioOrNull, durationMs).
     */
    fun stopRecording(): Pair<String?, Long> {
        val duration = (System.currentTimeMillis() - startedAtMs).coerceIn(0L, 15_000L)
        val file = currentFile
        stopRecordingInternal()
        if (file == null || !file.exists() || file.length() == 0L) {
            return null to duration
        }
        return runCatching {
            val bytes = file.readBytes()
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            file.delete()
            if (encoded.length <= 118_000) {
                encoded to duration
            } else {
                null to duration
            }
        }.getOrElse {
            runCatching { file.delete() }
            null to duration
        }
    }

    fun playBase64(base64: String, onComplete: () -> Unit = {}, onError: () -> Unit = {}) {
        stopPlayback()
        runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val tempFile = File(context.cacheDir, "play_note_${System.currentTimeMillis()}.3gp")
            tempFile.writeBytes(bytes)
            val mp = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    runCatching { tempFile.delete() }
                    stopPlayback()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    runCatching { tempFile.delete() }
                    stopPlayback()
                    onError()
                    true
                }
                prepare()
                start()
            }
            player = mp
        }.onFailure {
            stopPlayback()
            onError()
        }
    }

    fun stopPlayback() {
        runCatching {
            player?.stop()
        }
        runCatching {
            player?.release()
        }
        player = null
    }

    private fun stopRecordingInternal() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        currentFile = null
    }

    fun release() {
        stopRecordingInternal()
        stopPlayback()
    }
}
