package com.example.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates real tactile vibrations and stereo AudioTrack tones:
 * - Continuous pitch-mapped object tone while finger drags over camera objects
 * - Left/right ear stereo warning beeps for Walking Obstacle Mode
 * - Edge & word tick haptics for Book Reading Mode
 */
class HapticAudioEngine(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    @Volatile var hapticsEnabled: Boolean = true
    @Volatile var soundEnabled: Boolean = true

    private var toneJob: Job? = null
    private var currentFrequencyHz: Float = 0f
    private var currentPan: Float = 0f // -1f left, 0f center, 1f right
    private var obstacleLoopJob: Job? = null

    fun pitchForObjectLabel(label: String): Float {
        val lower = label.lowercase()
        return when {
            lower.contains("person") || lower.contains("human") || lower.contains("face") -> 520f
            lower.contains("chair") || lower.contains("seat") || lower.contains("couch") || lower.contains("sofa") -> 310f
            lower.contains("table") || lower.contains("desk") || lower.contains("furniture") -> 250f
            lower.contains("door") || lower.contains("wall") || lower.contains("building") -> 190f
            lower.contains("bottle") || lower.contains("cup") || lower.contains("food") || lower.contains("plant") -> 660f
            lower.contains("laptop") || lower.contains("phone") || lower.contains("screen") || lower.contains("tv") -> 740f
            lower.contains("car") || lower.contains("vehicle") || lower.contains("stairs") -> 160f
            else -> 420f
        }
    }

    fun startOrUpdateContinuousTone(frequencyHz: Float, pan: Float = 0f) {
        currentFrequencyHz = frequencyHz
        currentPan = pan.coerceIn(-1f, 1f)
        if (!soundEnabled) {
            stopContinuousTone()
            return
        }
        if (toneJob?.isActive == true) return
        toneJob = scope.launch {
            val sampleRate = 22050
            val bufferFrames = sampleRate / 20 // 50ms chunks
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(bufferFrames * 4)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val pcm = ShortArray(bufferFrames * 2)
            var phase = 0.0
            track.play()
            try {
                while (isActive && currentFrequencyHz > 0f && soundEnabled) {
                    val freq = currentFrequencyHz.toDouble()
                    val panNow = currentPan
                    val leftGain = ((1f - panNow) * 0.5f).coerceIn(0f, 1f) * 0.35f
                    val rightGain = ((1f + panNow) * 0.5f).coerceIn(0f, 1f) * 0.35f
                    val step = 2.0 * PI * freq / sampleRate
                    for (i in 0 until bufferFrames) {
                        val sample = sin(phase)
                        phase += step
                        if (phase > 2.0 * PI) phase -= 2.0 * PI
                        pcm[i * 2] = (sample * leftGain * Short.MAX_VALUE).toInt().toShort()
                        pcm[i * 2 + 1] = (sample * rightGain * Short.MAX_VALUE).toInt().toShort()
                    }
                    track.write(pcm, 0, pcm.size)
                }
            } finally {
                runCatching {
                    track.stop()
                    track.release()
                }
            }
        }
    }

    fun stopContinuousTone() {
        currentFrequencyHz = 0f
        toneJob?.cancel()
        toneJob = null
    }

    fun playShortBeep(frequencyHz: Float, durationMs: Int = 90, pan: Float = 0f) {
        if (!soundEnabled) return
        scope.launch {
            val sampleRate = 22050
            val frames = ((sampleRate * durationMs) / 1000).coerceAtLeast(256)
            val pcm = ShortArray(frames * 2)
            val leftGain = ((1f - pan.coerceIn(-1f, 1f)) * 0.5f) * 0.45f
            val rightGain = ((1f + pan.coerceIn(-1f, 1f)) * 0.5f) * 0.45f
            for (i in 0 until frames) {
                val env = when {
                    i < frames / 10 -> i / (frames / 10f)
                    i > frames * 9 / 10 -> (frames - i) / (frames / 10f)
                    else -> 1f
                }
                val s = sin(2.0 * PI * frequencyHz * i / sampleRate) * env
                pcm[i * 2] = (s * leftGain * Short.MAX_VALUE).toInt().toShort()
                pcm[i * 2 + 1] = (s * rightGain * Short.MAX_VALUE).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            runCatching {
                track.write(pcm, 0, pcm.size)
                track.play()
                delay(durationMs.toLong() + 40L)
                track.stop()
                track.release()
            }
        }
    }

    fun updateObstacleFeedback(guidance: com.example.data.model.ObstacleGuidance) {
        val cue = com.example.camera.ObstacleAnalysisEngine.computeFeedbackCue(guidance)
        if (!cue.shouldPlay) {
            stopObstacleLoop()
            return
        }
        if (obstacleLoopJob?.isActive == true) return
        obstacleLoopJob = scope.launch {
            playShortBeep(frequencyHz = cue.frequencyHz, durationMs = cue.durationMs, pan = cue.pan)
            if (cue.vibrationPattern.isNotEmpty()) {
                vibratePatternWithAmplitudes(cue.vibrationPattern, cue.vibrationAmplitudes)
            }
            delay(cue.intervalMs)
            obstacleLoopJob = null
        }
    }

    /**
     * Plays distinct obstacle pulses:
     * Left obstacle = low tone panned left + double short pulse vibration
     * Right obstacle = high tone panned right + single longer pulse vibration
     * Faster interval when obstacle is closer.
     */
    fun updateObstacleFeedback(leftProximity: Float, rightProximity: Float, centerProximity: Float) {
        updateObstacleFeedback(
            com.example.data.model.ObstacleGuidance(
                leftProximity = leftProximity,
                rightProximity = rightProximity,
                centerProximity = centerProximity
            )
        )
    }

    fun stopObstacleLoop() {
        obstacleLoopJob?.cancel()
        obstacleLoopJob = null
    }

    fun vibrateTick() {
        vibrateOneShot(25L, 120)
    }

    fun vibrateEdge() {
        vibrateOneShot(45L, 190)
    }

    fun vibrateWordPulse() {
        vibrateOneShot(20L, 100)
    }

    fun vibrateObjectTouch(proximity: Float) {
        val amp = (80 + (proximity * 165)).toInt().coerceIn(60, 255)
        vibrateOneShot(60L, amp)
    }

    fun vibrateObjectEdgeCrossing(pan: Float) {
        playShortBeep(frequencyHz = 680f, durationMs = 36, pan = pan)
        vibratePatternWithAmplitudes(longArrayOf(0, 28, 22, 28), intArrayOf(0, 210, 0, 140))
    }

    fun vibrateGestureConfirmed() {
        vibratePattern(longArrayOf(0, 35, 30, 55))
    }

    fun playDirectModeFirstVibration(settings: com.example.data.model.DirectTouchSettings) {
        if (!settings.firstVibrationEnabled) return
        val safe = settings.normalized()
        vibrateOneShotIgnoreMaster(safe.firstVibrationDurationMs, safe.firstVibrationStrength)
    }

    fun playDirectModeSecondVibration(settings: com.example.data.model.DirectTouchSettings) {
        if (!settings.secondVibrationEnabled) return
        val safe = settings.normalized()
        if (safe.secondVibrationDoublePulse) {
            val d = safe.secondVibrationDurationMs
            vibratePatternIgnoreMaster(
                longArrayOf(0, d, 75L, d),
                intArrayOf(0, safe.secondVibrationStrength, 0, safe.secondVibrationStrength)
            )
        } else {
            vibrateOneShotIgnoreMaster(safe.secondVibrationDurationMs, safe.secondVibrationStrength)
        }
    }

    private fun vibrateOneShotIgnoreMaster(durationMs: Long, amplitude: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val safeAmp = if (v.hasAmplitudeControl()) amplitude.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
            v.vibrate(VibrationEffect.createOneShot(durationMs, safeAmp))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(durationMs)
        }
    }

    private fun vibratePatternIgnoreMaster(pattern: LongArray, amplitudes: IntArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (v.hasAmplitudeControl() && amplitudes.size == pattern.size) {
                v.vibrate(VibrationEffect.createWaveform(pattern, amplitudes, -1))
            } else {
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    fun vibrateOneShot(durationMs: Long, amplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE) {
        if (!hapticsEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val safeAmp = if (v.hasAmplitudeControl()) amplitude.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
            v.vibrate(VibrationEffect.createOneShot(durationMs, safeAmp))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(durationMs)
        }
    }

    fun vibratePattern(pattern: LongArray) {
        if (!hapticsEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    private fun vibratePatternWithAmplitudes(pattern: LongArray, amplitudes: IntArray) {
        if (!hapticsEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (v.hasAmplitudeControl() && amplitudes.size == pattern.size) {
                v.vibrate(VibrationEffect.createWaveform(pattern, amplitudes, -1))
            } else {
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    fun stopAll() {
        stopContinuousTone()
        stopObstacleLoop()
        vibrator?.cancel()
    }
}
