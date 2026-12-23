package dev.felpipi.questfbt

import kotlin.math.abs
import kotlin.math.exp

/**
 * Stabilizes OSC tracker Euler rotations and locks axes that the current estimator
 * does not actually observe. Tracker order: hip, feet, chest, knees, elbows.
 * Euler components are X=pitch, Y=yaw, Z=roll (degrees).
 */
class AxisLock {
    private val previous = Array(8) { V3.ZERO }
    private val initialized = BooleanArray(8)

    fun apply(rotations: Array<V3>, pose: Int, dtIn: Float): Array<V3> {
        require(rotations.size == 8) { "Expected 8 tracker rotations" }
        val dt = dtIn.coerceIn(0.008f, 0.1f)
        val lying = pose in 4..6
        val out = Array(8) { V3.ZERO }

        for (i in rotations.indices) {
            val raw = rotations[i]
            // The estimator has no reliable roll observation while upright.
            // Lock roll on torso/limbs; preserve authored cross-legged and lying rotations.
            val target = when {
                lying -> raw
                i == 0 || i == 3 -> V3(raw.x.coerceIn(-55f, 55f), raw.y, 0f) // hip/chest: pitch + yaw
                i == 1 || i == 2 -> V3(raw.x.coerceIn(-65f, 65f), raw.y, if (pose == 2) raw.z.coerceIn(-35f, 35f) else 0f)
                else -> V3(0f, raw.y, 0f) // knees/elbows: yaw only
            }

            if (!initialized[i]) {
                previous[i] = target
                initialized[i] = true
                out[i] = normalize(target)
                continue
            }

            val old = previous[i]
            // Unwrap around +/-180 before filtering, then cap angular velocity to reject flips.
            fun axis(a: Float, b: Float, smooth: Boolean): Float {
                val delta = angDiff(b, a)
                val maxStep = 1080f * dt
                val bounded = delta.coerceIn(-maxStep, maxStep)
                // Keep yaw phase-aligned with the positions (especially during turns/spins).
                // Pitch/roll are less directly observed, so smooth those more aggressively.
                val alpha = if (smooth) 1f - exp(-dt * 22f) else 1f
                return a + bounded * alpha
            }
            val filtered = V3(axis(old.x, target.x, true), axis(old.y, target.y, false), axis(old.z, target.z, true))
            previous[i] = filtered
            out[i] = normalize(filtered)
        }
        return out
    }

    fun reset() { for (i in initialized.indices) initialized[i] = false }

    private fun normalize(v: V3) = V3(wrap(v.x), wrap(v.y), wrap(v.z))
    private fun wrap(v: Float): Float {
        var x = v % 360f
        if (x > 180f) x -= 360f
        if (x < -180f) x += 360f
        return if (abs(x) < 0.0001f) 0f else x
    }
}
