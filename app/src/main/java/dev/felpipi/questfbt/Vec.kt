package dev.felpipi.questfbt

import kotlin.math.sqrt

data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = V3(x * s, y * s, z * s)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun len() = sqrt(dot(this))
    fun norm(): V3 { val l = len(); return if (l < 1e-6f) V3(0f, 0f, 0f) else this * (1f / l) }
    fun horiz() = V3(x, 0f, z)
    companion object { val ZERO = V3(0f, 0f, 0f) }
}

fun lerp(a: V3, b: V3, t: Float) = a + (b - a) * t

fun angDiff(a: Float, b: Float): Float {
    var d = (a - b) % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}
