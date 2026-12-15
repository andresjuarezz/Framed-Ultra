package com.andres.framedultra.spatial

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.camera.SensorFovProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

class SpatialGuidanceEngineImpl(
    context: Context,
    private val hapticEngine: SpatialHapticEngine? = null
) : SpatialGuidanceEngine, SensorEventListener {

    private val sensorManager = context.applicationContext
        .getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val filter = AdaptiveQuaternionFilter()
    private val tracker = SpatialAnchorTracker()
    private val isTracking = AtomicBoolean(false)

    @Volatile
    private var latestOrientation: Quaternion = Quaternion.IDENTITY

    @Volatile
    private var hasAnchoredTarget: Boolean = false

    private val _guidanceState = MutableStateFlow(GuidanceState())
    override val guidanceState: StateFlow<GuidanceState> = _guidanceState.asStateFlow()

    override fun startSensorTracking() {
        val sensor = rotationSensor ?: return
        if (isTracking.compareAndSet(false, true)) {
            filter.reset()
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_FASTEST
            )
        }
    }

    override fun stopSensorTracking() {
        if (isTracking.compareAndSet(true, false)) {
            sensorManager.unregisterListener(this)
        }
    }

    override fun anchorCandidate(
        candidate: FramingCandidate,
        scanZoomRatio: Float,
        baseSensorFov: SensorFovProfile
    ) {
        synchronized(tracker) {
            tracker.anchorCandidate(
                candidate = candidate,
                scanOrientation = latestOrientation,
                scanZoomRatio = scanZoomRatio,
                baseSensorFov = baseSensorFov
            )
            hasAnchoredTarget = true
            hapticEngine?.reset()
            val initialState = tracker.evaluate(
                currentOrientation = latestOrientation,
                timestampMs = SystemClock.elapsedRealtime()
            )
            _guidanceState.value = initialState
        }
    }

    override fun clearAnchor() {
        synchronized(tracker) {
            hasAnchoredTarget = false
            tracker.clearAnchor()
            hapticEngine?.reset()
            _guidanceState.value = GuidanceState(active = false, lockState = LockState.IDLE)
        }
    }

    override fun updateLiveZoom(currentZoomRatio: Float) {
        synchronized(tracker) {
            tracker.updateLiveZoom(currentZoomRatio)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val type = event.sensor.type
        if (type != Sensor.TYPE_GAME_ROTATION_VECTOR && type != Sensor.TYPE_ROTATION_VECTOR) {
            return
        }
        val raw = Quaternion.fromRotationVector(event.values)
        val filtered = filter.filter(raw, event.timestamp)
        latestOrientation = filtered

        if (!hasAnchoredTarget) return

        val nowMs = SystemClock.elapsedRealtime()
        val nextState = synchronized(tracker) {
            tracker.evaluate(filtered, nowMs)
        }
        _guidanceState.value = nextState
        hapticEngine?.onGuidanceTick(nextState, nowMs)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op: GAME_ROTATION_VECTOR does not depend on magnetometer calibration
    }
}
