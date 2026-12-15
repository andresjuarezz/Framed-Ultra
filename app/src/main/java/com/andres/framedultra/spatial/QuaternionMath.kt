package com.andres.framedultra.spatial

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

data class Quaternion(
    val w: Float,
    val x: Float,
    val y: Float,
    val z: Float
) {
    fun normSquared(): Float = w * w + x * x + y * y + z * z

    fun normalized(): Quaternion {
        val len = sqrt(normSquared())
        if (len < 1e-6f) return IDENTITY
        val inv = 1f / len
        return Quaternion(w * inv, x * inv, y * inv, z * inv)
    }

    fun conjugate(): Quaternion = Quaternion(w, -x, -y, -z)

    operator fun times(other: Quaternion): Quaternion = Quaternion(
        w = w * other.w - x * other.x - y * other.y - z * other.z,
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w
    )

    fun dot(other: Quaternion): Float = w * other.w + x * other.x + y * other.y + z * other.z

    fun rotateVector(vx: Float, vy: Float, vz: Float): FloatArray {
        val qx = this.x
        val qy = this.y
        val qz = this.z
        val qw = this.w

        val tx = 2f * (qy * vz - qz * vy)
        val ty = 2f * (qz * vx - qx * vz)
        val tz = 2f * (qx * vy - qy * vx)

        return floatArrayOf(
            vx + qw * tx + (qy * tz - qz * ty),
            vy + qw * ty + (qz * tx - qx * tz),
            vz + qw * tz + (qx * ty - qy * tx)
        )
    }

    fun angularDistanceDeg(other: Quaternion): Float {
        val d = kotlin.math.abs(this.normalized().dot(other.normalized())).coerceIn(0f, 1f)
        val rad = 2f * acos(d)
        return (rad * 180.0 / PI).toFloat()
    }

    fun slerp(target: Quaternion, alpha: Float): Quaternion {
        val t = alpha.coerceIn(0f, 1f)
        val a = this.normalized()
        var b = target.normalized()
        var dot = a.dot(b)
        if (dot < 0f) {
            b = Quaternion(-b.w, -b.x, -b.y, -b.z)
            dot = -dot
        }
        if (dot > 0.9995f) {
            return Quaternion(
                w = a.w + t * (b.w - a.w),
                x = a.x + t * (b.x - a.x),
                y = a.y + t * (b.y - a.y),
                z = a.z + t * (b.z - a.z)
            ).normalized()
        }
        val theta0 = acos(dot.coerceIn(-1f, 1f))
        val sinTheta0 = sin(theta0)
        val theta = theta0 * t
        val sinTheta = sin(theta)
        val s0 = kotlin.math.cos(theta) - dot * sinTheta / sinTheta0
        val s1 = sinTheta / sinTheta0
        return Quaternion(
            w = s0 * a.w + s1 * b.w,
            x = s0 * a.x + s1 * b.x,
            y = s0 * a.y + s1 * b.y,
            z = s0 * a.z + s1 * b.z
        ).normalized()
    }

    companion object {
        val IDENTITY = Quaternion(1f, 0f, 0f, 0f)

        fun fromRotationVector(rv: FloatArray): Quaternion {
            if (rv.size < 3) return IDENTITY
            val x = rv[0]
            val y = rv[1]
            val z = rv[2]
            val w = if (rv.size >= 4) {
                rv[3]
            } else {
                val sq = 1f - x * x - y * y - z * z
                if (sq > 0f) sqrt(sq) else 0f
            }
            return Quaternion(w, x, y, z).normalized()
        }

        fun fromAxisAngle(ax: Float, ay: Float, az: Float, angleDeg: Float): Quaternion {
            val len = sqrt(ax * ax + ay * ay + az * az)
            if (len < 1e-6f) return IDENTITY
            val halfRad = (angleDeg * PI / 360.0).toFloat()
            val s = sin(halfRad) / len
            return Quaternion(
                w = kotlin.math.cos(halfRad),
                x = ax * s,
                y = ay * s,
                z = az * s
            ).normalized()
        }
    }
}

/**
 * Adaptive One-Euro-style SLERP orientation filter for 120 Hz GAME_ROTATION_VECTOR streams.
 * Eliminates micro-tremor at rest while keeping fast panning responsive with negligible lag.
 */
class AdaptiveQuaternionFilter(
    private val minCutoffHz: Float = 2.2f,
    private val speedSlope: Float = 0.08f
) {
    private var filtered: Quaternion? = null
    private var lastTimestampNs: Long = 0L

    fun reset() {
        filtered = null
        lastTimestampNs = 0L
    }

    fun filter(raw: Quaternion, timestampNs: Long): Quaternion {
        val normalizedRaw = raw.normalized()
        val prev = filtered
        if (prev == null || lastTimestampNs == 0L) {
            filtered = normalizedRaw
            lastTimestampNs = timestampNs
            return normalizedRaw
        }

        val dtSec = ((timestampNs - lastTimestampNs) / 1_000_000_000.0)
            .toFloat()
            .coerceIn(1e-4f, 0.1f)
        lastTimestampNs = timestampNs

        val angularVelocityDegPerSec = prev.angularDistanceDeg(normalizedRaw) / dtSec
        val cutoffHz = minCutoffHz + speedSlope * angularVelocityDegPerSec
        val tau = 1f / (2f * PI.toFloat() * cutoffHz)
        val alpha = (1f - exp(-dtSec / tau)).coerceIn(0.05f, 0.98f)

        val next = prev.slerp(normalizedRaw, alpha)
        filtered = next
        return next
    }
}
