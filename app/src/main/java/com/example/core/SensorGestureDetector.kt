package com.example.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import com.example.data.model.GestureType
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real accelerometer gesture detector for:
 * Shake phone, Double shake, Tilt left, Tilt right, Flip phone face down.
 * Uses DisplayManager rotation remapping so tilts work correctly in any orientation.
 */
class SensorGestureDetector(
    context: Context,
    private val onMotionGesture: (GestureType) -> Unit
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)

    private var isRunning = false
    private var lastTriggerTimeMs = 0L
    private var lastShakeTimeMs = 0L
    private var pendingSingleShake = false
    private var faceDownStartMs = 0L
    private var tiltStartMs = 0L
    private var pendingTilt: GestureType? = null

    fun start() {
        if (isRunning || accelerometer == null || sensorManager == null) return
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        isRunning = true
    }

    fun stop() {
        if (!isRunning) return
        sensorManager?.unregisterListener(this)
        isRunning = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val now = System.currentTimeMillis()
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val (ax, ay) = remapAxes(event.values[0], event.values[1], rotation)
        val az = event.values[2]

        val gForce = sqrt(ax * ax + ay * ay + az * az) / SensorManager.GRAVITY_EARTH

        // 1. Shake & Double Shake detection
        if (gForce > 2.45f && now - lastTriggerTimeMs > 450L) {
            if (pendingSingleShake && (now - lastShakeTimeMs) in 220L..900L) {
                pendingSingleShake = false
                lastTriggerTimeMs = now + 450L
                onMotionGesture(GestureType.DOUBLE_SHAKE)
                return
            } else if (!pendingSingleShake) {
                pendingSingleShake = true
                lastShakeTimeMs = now
                return
            }
        }
        if (pendingSingleShake && now - lastShakeTimeMs > 900L) {
            pendingSingleShake = false
            if (now - lastTriggerTimeMs > 450L) {
                lastTriggerTimeMs = now
                onMotionGesture(GestureType.SHAKE_PHONE)
                return
            }
        }

        // Cool-down for steady posture gestures
        if (now - lastTriggerTimeMs < 1300L) return

        // 2. Flip face down
        if (az < -7.8f && abs(ax) < 4.5f && abs(ay) < 4.5f) {
            if (faceDownStartMs == 0L) faceDownStartMs = now
            if (now - faceDownStartMs >= 650L) {
                faceDownStartMs = 0L
                lastTriggerTimeMs = now
                onMotionGesture(GestureType.FLIP_FACE_DOWN)
                return
            }
        } else {
            faceDownStartMs = 0L
        }

        // 3. Tilt left / right
        val currentTilt = when {
            ax > 6.8f && abs(ay) < 6.0f -> GestureType.TILT_LEFT
            ax < -6.8f && abs(ay) < 6.0f -> GestureType.TILT_RIGHT
            else -> null
        }
        if (currentTilt != null) {
            if (pendingTilt != currentTilt) {
                pendingTilt = currentTilt
                tiltStartMs = now
            } else if (now - tiltStartMs >= 600L) {
                pendingTilt = null
                tiltStartMs = 0L
                lastTriggerTimeMs = now
                onMotionGesture(currentTilt)
            }
        } else {
            pendingTilt = null
            tiltStartMs = 0L
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun remapAxes(rawX: Float, rawY: Float, rotation: Int): Pair<Float, Float> {
        return when (rotation) {
            Surface.ROTATION_90 -> -rawY to rawX
            Surface.ROTATION_180 -> -rawX to -rawY
            Surface.ROTATION_270 -> rawY to -rawX
            else -> rawX to rawY
        }
    }
}
