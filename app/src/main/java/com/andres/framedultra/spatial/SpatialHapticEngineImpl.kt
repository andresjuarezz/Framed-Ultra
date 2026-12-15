package com.andres.framedultra.spatial

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager

class SpatialHapticEngineImpl(
    context: Context
) : SpatialHapticEngine {

    private val vibrator = (context.applicationContext
        .getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator

    private val supportsTick = vibrator.areAllPrimitivesSupported(
        VibrationEffect.Composition.PRIMITIVE_LOW_TICK
    )
    private val supportsLockPrimitives = vibrator.areAllPrimitivesSupported(
        VibrationEffect.Composition.PRIMITIVE_CLICK,
        VibrationEffect.Composition.PRIMITIVE_THUD
    )

    private var lastPulseTimeMs: Long = 0L
    private var wasLocked: Boolean = false

    override fun onGuidanceTick(state: GuidanceState, timestampMs: Long) {
        if (!state.active || !vibrator.hasVibrator()) return

        if (state.lockState == LockState.LOCKED) {
            if (!wasLocked) {
                wasLocked = true
                triggerLockConfirm()
            }
            return
        }
        wasLocked = false

        val error = state.angularErrorDeg
        if (error > MAX_HAPTIC_ANGLE_DEG) return

        // Accelerating cadence: 420 ms at 20 deg down to 75 ms near lock threshold
        val proximity = (1f - ((error - 1.8f) / (MAX_HAPTIC_ANGLE_DEG - 1.8f))).coerceIn(0f, 1f)
        val cadenceMs = (420L - (345L * proximity).toLong()).coerceIn(75L, 420L)

        if (timestampMs - lastPulseTimeMs < cadenceMs) return
        lastPulseTimeMs = timestampMs

        val scale = (0.25f + 0.5f * proximity).coerceIn(0.2f, 0.8f)
        if (supportsTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale)
                .compose()
            vibrator.vibrate(effect)
        } else {
            val amp = (scale * 160).toInt().coerceIn(30, 180)
            vibrator.vibrate(VibrationEffect.createOneShot(12L, amp))
        }
    }

    override fun triggerLockConfirm() {
        if (!vibrator.hasVibrator()) return
        if (supportsLockPrimitives) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 45)
                .compose()
            vibrator.vibrate(effect)
        } else {
            vibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 18, 40, 28), intArrayOf(0, 180, 0, 255), -1)
            )
        }
    }

    override fun reset() {
        lastPulseTimeMs = 0L
        wasLocked = false
    }

    private companion object {
        const val MAX_HAPTIC_ANGLE_DEG = 20.0f
    }
}
