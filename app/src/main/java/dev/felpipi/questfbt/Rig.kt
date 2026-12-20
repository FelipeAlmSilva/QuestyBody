package dev.felpipi.questfbt

import kotlin.math.cos
import kotlin.math.sin

class Axes(val right: V3, val up: V3, val fwd: V3)

/** Unity (left-handed, Y up) Euler angles, applied Z, then X, then Y. Same convention VRChat uses for tracker rotations. */
object Rig {
    val NAMES = listOf("Quadril", "Pé E", "Pé D", "Peito", "Joelho E", "Joelho D", "Cotovelo E", "Cotovelo D")
    private const val D2R = 0.017453292f

    private fun rz(v: V3, d: Float): V3 { val a = d * D2R; val c = cos(a); val s = sin(a); return V3(v.x * c - v.y * s, v.x * s + v.y * c, v.z) }
    private fun rx(v: V3, d: Float): V3 { val a = d * D2R; val c = cos(a); val s = sin(a); return V3(v.x, v.y * c - v.z * s, v.y * s + v.z * c) }
    private fun ry(v: V3, d: Float): V3 { val a = d * D2R; val c = cos(a); val s = sin(a); return V3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c) }

    fun rotate(v: V3, e: V3): V3 = ry(rx(rz(v, e.z), e.x), e.y)
    fun axes(e: V3) = Axes(rotate(V3(1f, 0f, 0f), e), rotate(V3(0f, 1f, 0f), e), rotate(V3(0f, 0f, 1f), e))
    fun yawRotate(v: V3, yawDeg: Float): V3 = ry(v, yawDeg)
}
