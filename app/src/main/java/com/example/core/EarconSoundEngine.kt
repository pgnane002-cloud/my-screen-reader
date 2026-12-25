package com.example.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import com.example.data.model.CustomSoundScheme
import com.example.data.model.EarconToneSpec
import com.example.data.model.EarconType
import com.example.data.model.SoundFeedbackSettings
import com.example.data.model.SoundPresetScheme
import com.example.data.model.SoundTimingMode
import com.example.data.model.ToneWaveform
import com.example.data.model.VibrationStyle
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates all 25 screen-reader earcons completely offline using AudioTrack PCM synthesis,
 * plus optional custom audio file playback (SAF URIs) and per-item-type vibration patterns.
 */
class EarconSoundEngine(
    context: Context,
    private val hapticAudioEngine: HapticAudioEngine
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val schemeAdapter = moshi.adapter(CustomSoundScheme::class.java).indent("  ")

    @Volatile
    var settings: SoundFeedbackSettings = SoundFeedbackSettings()

    @Volatile
    var masterSoundAllowed: Boolean = true

    private var activeMediaPlayer: MediaPlayer? = null

    fun timingMode(): SoundTimingMode {
        val activePreset = SoundPresetScheme.fromId(settings.activeSchemeId)
        if (activePreset == SoundPresetScheme.SOUND_ONLY) return SoundTimingMode.SOUND_ONLY
        return SoundTimingMode.fromId(settings.timingModeId)
    }

    fun shouldMuteItemLabels(): Boolean {
        return settings.enabled && masterSoundAllowed && timingMode() == SoundTimingMode.SOUND_ONLY
    }

    fun activeCustomScheme(): CustomSoundScheme? {
        val id = settings.activeSchemeId
        return settings.customSchemes.find { it.id == id }
    }

    fun defaultToneSpecFor(type: EarconType, preset: SoundPresetScheme = SoundPresetScheme.DEFAULT): EarconToneSpec {
        val base = when (type) {
            EarconType.BUTTON -> EarconToneSpec(ToneWaveform.CLICK.id, 780f, 520f, 38)
            EarconType.HEADING -> EarconToneSpec(ToneWaveform.SINE.id, 260f, 220f, 110)
            EarconType.LINK -> EarconToneSpec(ToneWaveform.SINE.id, 1080f, 1280f, 70)
            EarconType.EDIT_EMPTY -> EarconToneSpec(ToneWaveform.CLICK.id, 620f, 440f, 42)
            EarconType.EDIT_FILLED -> EarconToneSpec(ToneWaveform.CLICK.id, 620f, 520f, 36, secondFreqHz = 780f, secondDelayMs = 42)
            EarconType.CHECKBOX_CHECKED -> EarconToneSpec(ToneWaveform.SINE.id, 520f, 520f, 55, secondFreqHz = 820f, secondDelayMs = 52)
            EarconType.CHECKBOX_UNCHECKED -> EarconToneSpec(ToneWaveform.SINE.id, 760f, 760f, 55, secondFreqHz = 460f, secondDelayMs = 52)
            EarconType.SWITCH_ON -> EarconToneSpec(ToneWaveform.TRIANGLE.id, 480f, 880f, 95)
            EarconType.SWITCH_OFF -> EarconToneSpec(ToneWaveform.TRIANGLE.id, 840f, 420f, 95)
            EarconType.RADIO_SELECTED -> EarconToneSpec(ToneWaveform.SINE.id, 640f, 720f, 65)
            EarconType.RADIO_UNSELECTED -> EarconToneSpec(ToneWaveform.TRIANGLE.id, 380f, 330f, 55)
            EarconType.SLIDER -> EarconToneSpec(ToneWaveform.SINE.id, 520f, 520f, 48)
            EarconType.LIST_ITEM -> EarconToneSpec(ToneWaveform.SINE.id, 440f, 410f, 34)
            EarconType.TAB_SELECTED -> EarconToneSpec(ToneWaveform.TRIANGLE.id, 880f, 1040f, 85)
            EarconType.TAB_UNSELECTED -> EarconToneSpec(ToneWaveform.SINE.id, 350f, 310f, 58)
            EarconType.IMAGE -> EarconToneSpec(ToneWaveform.CLICK.id, 920f, 300f, 50, secondFreqHz = 540f, secondDelayMs = 36)
            EarconType.DISABLED -> EarconToneSpec(ToneWaveform.TRIANGLE.id, 175f, 125f, 105)
            EarconType.BOUNDARY -> EarconToneSpec(ToneWaveform.SINE.id, 520f, 520f, 45, secondFreqHz = 520f, secondDelayMs = 68)
            EarconType.FOCUS_NEXT -> EarconToneSpec(ToneWaveform.CLICK.id, 560f, 660f, 24)
            EarconType.FOCUS_PREV -> EarconToneSpec(ToneWaveform.CLICK.id, 520f, 420f, 24)
            EarconType.ACTIVATE -> EarconToneSpec(ToneWaveform.TRIANGLE.id, 540f, 920f, 62, secondFreqHz = 1080f, secondDelayMs = 45)
            EarconType.BACK_HOME -> EarconToneSpec(ToneWaveform.SINE.id, 660f, 320f, 115)
            EarconType.CANNOT_MOVE -> EarconToneSpec(ToneWaveform.SQUARE.id, 190f, 130f, 85)
            EarconType.WINDOW_OPENED -> EarconToneSpec(ToneWaveform.SINE.id, 440f, 554f, 85, secondFreqHz = 659f, secondDelayMs = 70)
            EarconType.NOTIFICATION -> EarconToneSpec(ToneWaveform.SINE.id, 784f, 784f, 100, secondFreqHz = 1046f, secondDelayMs = 88)
        }

        return when (preset) {
            SoundPresetScheme.DEFAULT -> base
            SoundPresetScheme.SOFT -> base.copy(
                waveformId = ToneWaveform.SINE.id,
                startFreqHz = (base.startFreqHz * 0.80f).coerceAtLeast(110f),
                endFreqHz = (base.endFreqHz * 0.80f).coerceAtLeast(100f),
                durationMs = (base.durationMs * 1.15f).toInt().coerceIn(30, 220),
                secondFreqHz = if (base.secondFreqHz > 0f) base.secondFreqHz * 0.80f else 0f
            )
            SoundPresetScheme.SHARP -> base.copy(
                waveformId = if (base.waveformId == ToneWaveform.SINE.id) ToneWaveform.SQUARE.id else ToneWaveform.CLICK.id,
                startFreqHz = (base.startFreqHz * 1.25f).coerceAtMost(2400f),
                endFreqHz = (base.endFreqHz * 1.25f).coerceAtMost(2600f),
                durationMs = (base.durationMs * 0.80f).toInt().coerceIn(18, 160),
                secondFreqHz = if (base.secondFreqHz > 0f) (base.secondFreqHz * 1.25f).coerceAtMost(2600f) else 0f
            )
            SoundPresetScheme.MUSICAL -> base.copy(
                waveformId = ToneWaveform.TRIANGLE.id,
                startFreqHz = snapToPentatonic(base.startFreqHz),
                endFreqHz = snapToPentatonic(base.endFreqHz),
                durationMs = (base.durationMs * 1.35f).toInt().coerceIn(45, 240),
                secondFreqHz = if (base.secondFreqHz > 0f) snapToPentatonic(base.secondFreqHz) else snapToPentatonic(base.startFreqHz * 1.25f),
                secondDelayMs = if (base.secondDelayMs > 0) base.secondDelayMs else 65
            )
            SoundPresetScheme.SOUND_ONLY -> base.copy(
                durationMs = (base.durationMs * 1.25f).toInt().coerceIn(40, 230)
            )
        }
    }

    fun defaultVibrationFor(type: EarconType): VibrationStyle {
        return when (type) {
            EarconType.BUTTON -> VibrationStyle.LIGHT_TICK
            EarconType.HEADING -> VibrationStyle.MEDIUM_PULSE
            EarconType.LINK -> VibrationStyle.LIGHT_TICK
            EarconType.EDIT_EMPTY, EarconType.EDIT_FILLED -> VibrationStyle.LIGHT_TICK
            EarconType.CHECKBOX_CHECKED, EarconType.SWITCH_ON -> VibrationStyle.RISING
            EarconType.CHECKBOX_UNCHECKED, EarconType.SWITCH_OFF -> VibrationStyle.FALLING
            EarconType.RADIO_SELECTED -> VibrationStyle.DOUBLE_TAP
            EarconType.RADIO_UNSELECTED -> VibrationStyle.LIGHT_TICK
            EarconType.SLIDER -> VibrationStyle.LIGHT_TICK
            EarconType.LIST_ITEM -> VibrationStyle.NONE
            EarconType.TAB_SELECTED -> VibrationStyle.DOUBLE_TAP
            EarconType.TAB_UNSELECTED -> VibrationStyle.NONE
            EarconType.IMAGE -> VibrationStyle.LIGHT_TICK
            EarconType.DISABLED -> VibrationStyle.HEAVY_THUD
            EarconType.BOUNDARY -> VibrationStyle.DOUBLE_TAP
            EarconType.FOCUS_NEXT, EarconType.FOCUS_PREV -> VibrationStyle.NONE
            EarconType.ACTIVATE -> VibrationStyle.DOUBLE_TAP
            EarconType.BACK_HOME -> VibrationStyle.FALLING
            EarconType.CANNOT_MOVE -> VibrationStyle.HEAVY_THUD
            EarconType.WINDOW_OPENED -> VibrationStyle.RISING
            EarconType.NOTIFICATION -> VibrationStyle.DOUBLE_TAP
        }
    }

    fun resolveToneSpec(type: EarconType, sliderValue: Float? = null): EarconToneSpec {
        val custom = activeCustomScheme()?.toneOverrides?.get(type.id)
        val spec = custom ?: defaultToneSpecFor(
            type,
            SoundPresetScheme.fromId(settings.activeSchemeId) ?: SoundPresetScheme.DEFAULT
        )
        if (type == EarconType.SLIDER && sliderValue != null) {
            val ratio = sliderValue.coerceIn(0f, 1f)
            val freq = 260f + ratio * 840f
            return spec.copy(startFreqHz = freq, endFreqHz = freq)
        }
        return spec
    }

    fun resolveVibrationStyle(type: EarconType): VibrationStyle {
        val schemeOverride = activeCustomScheme()?.vibrationOverrides?.get(type.id)
        val globalOverride = settings.vibrationByType[type.id]
        val chosenId = schemeOverride ?: globalOverride
        return if (chosenId != null) VibrationStyle.fromId(chosenId) else defaultVibrationFor(type)
    }

    /**
     * Play an earcon and its optional vibration pattern.
     * Returns true if audio played so callers can add a tiny delay for BEFORE_SPEECH mode.
     */
    fun play(
        type: EarconType,
        sliderValue: Float? = null,
        forcePlay: Boolean = false
    ): Boolean {
        val vibStyle = resolveVibrationStyle(type)
        triggerVibration(vibStyle)

        if (!forcePlay && (!settings.enabled || !masterSoundAllowed)) {
            return false
        }
        val gain = settings.volume.coerceIn(0.05f, 1.0f)
        val customUri = activeCustomScheme()?.customAudioUris?.get(type.id)
        if (!customUri.isNullOrBlank()) {
            val playedCustom = playCustomAudioUri(customUri, gain)
            if (playedCustom) return true
        }
        val spec = resolveToneSpec(type, sliderValue)
        playToneSpec(spec, gain)
        return true
    }

    fun previewSpec(spec: EarconToneSpec, vibrationStyle: VibrationStyle = VibrationStyle.NONE) {
        triggerVibration(vibrationStyle)
        playToneSpec(spec, settings.volume.coerceIn(0.1f, 1.0f))
    }

    fun previewAudioUri(uriString: String): Boolean {
        return playCustomAudioUri(uriString, settings.volume.coerceIn(0.1f, 1.0f))
    }

    private fun triggerVibration(style: VibrationStyle) {
        when (style) {
            VibrationStyle.NONE -> Unit
            VibrationStyle.LIGHT_TICK -> hapticAudioEngine.vibrateOneShot(22L, 115)
            VibrationStyle.DOUBLE_TAP -> hapticAudioEngine.vibratePattern(longArrayOf(0, 28, 36, 28))
            VibrationStyle.MEDIUM_PULSE -> hapticAudioEngine.vibrateOneShot(48L, 175)
            VibrationStyle.HEAVY_THUD -> hapticAudioEngine.vibrateOneShot(82L, 255)
            VibrationStyle.RISING -> hapticAudioEngine.vibratePattern(longArrayOf(0, 22, 32, 48))
            VibrationStyle.FALLING -> hapticAudioEngine.vibratePattern(longArrayOf(0, 48, 32, 22))
        }
    }

    private fun playCustomAudioUri(uriString: String, gain: Float): Boolean {
        return runCatching {
            val uri = Uri.parse(uriString)
            scope.launch {
                runCatching {
                    activeMediaPlayer?.release()
                    val player = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(appContext, uri)
                        setVolume(gain, gain)
                        setOnCompletionListener { mp ->
                            runCatching { mp.release() }
                            if (activeMediaPlayer === mp) activeMediaPlayer = null
                        }
                        setOnErrorListener { mp, _, _ ->
                            runCatching { mp.release() }
                            if (activeMediaPlayer === mp) activeMediaPlayer = null
                            true
                        }
                        prepare()
                        start()
                    }
                    activeMediaPlayer = player
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun playToneSpec(spec: EarconToneSpec, volume: Float) {
        scope.launch {
            val sampleRate = 22050
            val firstDurMs = spec.durationMs.coerceIn(15, 320)
            val hasSecond = spec.secondFreqHz > 40f && spec.secondDelayMs > 0
            val totalDurMs = if (hasSecond) {
                (spec.secondDelayMs + firstDurMs).coerceIn(40, 650)
            } else {
                firstDurMs
            }
            val totalFrames = ((sampleRate * totalDurMs) / 1000).coerceAtLeast(256)
            val pcm = ShortArray(totalFrames)
            val waveform = ToneWaveform.fromId(spec.waveformId)
            val maxGain = (volume * 0.55f).coerceIn(0.05f, 0.7f)

            renderSegment(
                target = pcm,
                sampleRate = sampleRate,
                startFrame = 0,
                durationMs = firstDurMs,
                startFreq = spec.startFreqHz.coerceIn(80f, 3200f),
                endFreq = spec.endFreqHz.coerceIn(80f, 3200f),
                waveform = waveform,
                gain = maxGain
            )
            if (hasSecond) {
                val offsetFrames = ((sampleRate * spec.secondDelayMs) / 1000).coerceIn(0, totalFrames - 1)
                renderSegment(
                    target = pcm,
                    sampleRate = sampleRate,
                    startFrame = offsetFrames,
                    durationMs = firstDurMs,
                    startFreq = spec.secondFreqHz.coerceIn(80f, 3200f),
                    endFreq = spec.secondFreqHz.coerceIn(80f, 3200f),
                    waveform = waveform,
                    gain = maxGain
                )
            }

            runCatching {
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
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                delay(totalDurMs.toLong() + 45L)
                track.stop()
                track.release()
            }
        }
    }

    private fun renderSegment(
        target: ShortArray,
        sampleRate: Int,
        startFrame: Int,
        durationMs: Int,
        startFreq: Float,
        endFreq: Float,
        waveform: ToneWaveform,
        gain: Float
    ) {
        val frames = ((sampleRate * durationMs) / 1000).coerceAtLeast(120)
        val attack = (frames * 0.12f).toInt().coerceAtLeast(12)
        val release = (frames * 0.25f).toInt().coerceAtLeast(24)
        var phase = 0.0
        for (i in 0 until frames) {
            val idx = startFrame + i
            if (idx >= target.size) break
            val progress = i.toFloat() / frames.toFloat()
            val freq = startFreq + (endFreq - startFreq) * progress
            val env = when {
                i < attack -> i.toFloat() / attack.toFloat()
                i > frames - release -> ((frames - i).toFloat() / release.toFloat()).coerceAtLeast(0f)
                else -> 1f
            }
            phase += 2.0 * PI * freq / sampleRate
            if (phase > 2.0 * PI) phase -= 2.0 * PI
            val raw = when (waveform) {
                ToneWaveform.SINE -> sin(phase)
                ToneWaveform.TRIANGLE -> (2.0 / PI) * kotlin.math.asin(sin(phase))
                ToneWaveform.SQUARE -> if (sin(phase) >= 0.0) 0.55 else -0.55
                ToneWaveform.CLICK -> {
                    val decay = (1.0 - progress).let { it * it }
                    val noise = if (i < 45) (Random.nextFloat() * 0.45f - 0.225f) else 0f
                    (sin(phase) * 0.85 + noise) * decay
                }
            }
            val mixed = target[idx] + (raw * env * gain * Short.MAX_VALUE).toInt()
            target[idx] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun snapToPentatonic(freq: Float): Float {
        val scale = floatArrayOf(
            220f, 261.6f, 293.7f, 329.6f, 392f, 440f,
            523.3f, 587.3f, 659.3f, 784f, 880f, 1046.5f, 1174.7f, 1318.5f
        )
        return scale.minByOrNull { abs(it - freq) } ?: freq
    }

    fun exportSchemeJson(scheme: CustomSoundScheme): String {
        return schemeAdapter.toJson(scheme)
    }

    fun importSchemeJson(json: String): Result<CustomSoundScheme> {
        return runCatching {
            val parsed = schemeAdapter.fromJson(json)
                ?: error("Could not read sound scheme file. Pick a valid JSON file.")
            if (parsed.name.isBlank()) {
                error("Sound scheme file is missing a name.")
            }
            parsed.copy(
                id = if (parsed.id.isBlank() || parsed.id.startsWith("preset_")) {
                    "scheme_${System.currentTimeMillis()}"
                } else {
                    parsed.id
                }
            )
        }
    }

    fun stopAll() {
        runCatching {
            activeMediaPlayer?.stop()
            activeMediaPlayer?.release()
        }
        activeMediaPlayer = null
    }
}
