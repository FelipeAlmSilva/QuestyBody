package dev.felpipi.questfbt

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Tracker order: 1 hip, 2 L foot, 3 R foot, 4 chest, 5 L knee, 6 R knee, 7 L elbow, 8 R elbow */
class Frame(
    val pos: Array<V3>, val rot: Array<V3>,
    val speed: Float, val lean: Float, val crouch: Boolean, val dancing: Float, val pose: Int
)

class BodyEstimator {
    @Volatile var resetRequested = false
    @Volatile var lockRequest = 0          // 1 lock, 2 unlock
    @Volatile var locked = false
    @Volatile var crossUntil = 0L
    @Volatile var poseOverride = -1        // -1 usa o global; 0 automático; 1..6 pose fixa (usado pelo simulador)
    @Volatile var forceDance = false
    private var goodYaw = 0f
    @Volatile private var moveReq = -1
    @Volatile private var moveSideReq = 1
    fun triggerMove(kind: Int, side: Int) { moveSideReq = side; moveReq = kind }

    private var inited = false
    private var bodyYaw = 0f
    private var lieYaw = 0f
    private var lastPose = 0
    private var lastHead = V3.ZERO
    private var vel = V3.ZERO
    private val planted = arrayOf(V3.ZERO, V3.ZERO)
    private val stepping = BooleanArray(2)
    private val stepT = FloatArray(2)
    private val stepFrom = arrayOf(V3.ZERO, V3.ZERO)
    private val stepTo = arrayOf(V3.ZERO, V3.ZERO)

    private var moveKind = -1
    private var moveSide = 1
    private var moveT = 0f
    private var moveDur = 0.5f

    private var ymean = 0f; private var prevY = 0f; private var vyS = 0f
    private var osc2 = 0f; private var v2 = 0f
    private var chestK = 0f
    private val prevMid = Array(4) { V3.ZERO }
    private var prevMidOk = false
    private var leanS = 0f
    private var stillT = 0f
    private var autoPose = 0

    private val lockPos = Array(8) { V3.ZERO }
    private val lockRot = Array(8) { V3.ZERO }
    private var lockHead = V3.ZERO

    private fun fwdOf(yaw: Float): V3 { val r = yaw * (PI.toFloat() / 180f); return V3(sin(r), 0f, cos(r)) }
    private fun rightOf(yaw: Float): V3 { val r = yaw * (PI.toFloat() / 180f); return V3(cos(r), 0f, -sin(r)) }

    private fun twoBone(root: V3, end: V3, l1: Float, l2: Float, pole: V3): V3 {
        val toEnd = end - root
        val d = toEnd.len().coerceIn(abs(l1 - l2) + 0.01f, (l1 + l2) * 0.999f)
        val axis = toEnd.norm()
        val a = (l1 * l1 - l2 * l2 + d * d) / (2f * d)
        val h = sqrt((l1 * l1 - a * a).coerceAtLeast(0f))
        var p = pole - axis * pole.dot(axis)
        if (p.len() < 0.2f) p = V3(0f, 1f, 0f) - axis * axis.y   // eixo paralelo ao polo: dobra pra cima
        p = p.norm()
        return root + axis * a + p * h
    }

    private fun plant(head: V3, s: Float, stance: Float) {
        val f = fwdOf(bodyYaw); val r = rightOf(bodyYaw)
        for (i in 0..1) {
            val side = if (i == 0) -1f else 1f
            planted[i] = V3(head.x - f.x * 0.07f * s + r.x * side * stance, 0f, head.z - f.z * 0.07f * s + r.z * side * stance)
            stepping[i] = false
        }
    }

    fun update(head: V3, headYaw: Float, lh: V3?, rh: V3?, dtIn: Float): Frame {
        val cfg = Shared.cfg
        val dt = dtIn.coerceIn(0.008f, 0.1f)
        val s = cfg.height / 1.68f
        val userPose = if (poseOverride >= 0) poseOverride else if (Shared.avatarPose > 0) Shared.avatarPose else Shared.uiPose
        val stanceW = 0.10f * s * cfg.stance
        val legLen = 0.53f * cfg.height

        if (!inited || resetRequested) {
            bodyYaw = headYaw; lastHead = head; vel = V3.ZERO
            ymean = head.y; prevY = head.y; vyS = 0f; osc2 = 0f; v2 = 0f
            plant(head, s, stanceW)
            goodYaw = bodyYaw; prevMidOk = false
            inited = true; resetRequested = false; lastPose = userPose
        }
        val raw = (head - lastHead).horiz() * (1f / dt)
        vel = lerp(vel, raw, 1f - exp(-dt * 10f))
        lastHead = head
        val speed = vel.len()

        val vyRaw = (head.y - prevY) / dt; prevY = head.y
        vyS += (vyRaw - vyS) * (1f - exp(-dt * 12f))

        // Automatic pose (only when the user left the pose on "Automático"): parado e com a cabeça baixa por
        // alguns segundos = sentado / no chão / deitado. Volta a ficar em pé quando a cabeça sobe ou ele anda.
        if (userPose == 0) {
            val r = head.y / (0.93f * cfg.height)
            stillT = if (speed < 0.25f && abs(vyS) < 0.2f) stillT + dt else 0f
            if (autoPose != 0 && (r > 0.90f || speed > 0.6f)) autoPose = 0
            if (r < 0.22f) autoPose = 4
            if (stillT > 1.5f) {
                val cand = when { r < 0.25f -> 4; r < 0.62f && r >= 0.38f -> 2; r < 0.86f && r >= 0.62f -> 1; else -> 0 }
                if (cand != 0 && cand != autoPose && !(autoPose == 4 && r >= 0.25f && r < 0.38f)) autoPose = cand
            }
        } else { autoPose = 0; stillT = 0f }
        val pose = if (userPose != 0) userPose else autoPose
        val lying = pose in 4..6

        if (pose != lastPose) {
            if (lying) lieYaw = goodYaw
            prevMidOk = false
            if (pose == 0) plant(head, s, stanceW)
            lastPose = pose
        }

        if (!lying) {
            val diff = angDiff(headYaw, bodyYaw)
            if (abs(diff) > 30f) {
                bodyYaw += (diff - (if (diff > 0) 30f else -30f)) * (1f - exp(-dt * 8f))
            }
            if (pose == 0 && speed > 0.4f) {
                val moveYaw = atan2(vel.x, vel.z) * (180f / PI.toFloat())
                if (abs(angDiff(moveYaw, headYaw)) < 100f) bodyYaw += angDiff(moveYaw, bodyYaw) * (1f - exp(-dt * 4f))
            }
        }
        if (!lying && head.y > 0.6f * 0.93f * cfg.height) goodYaw = bodyYaw
        val fwd = fwdOf(bodyYaw); val right = rightOf(bodyYaw)

        // beat detection for dance mode
        ymean += (head.y - ymean) * (1f - exp(-dt * 1f))
        val osc = head.y - ymean
        val k = 1f - exp(-dt * 1.5f)
        osc2 += (osc * osc - osc2) * k; v2 += (vyS * vyS - v2) * k
        var dance = 0f; var dPhase = 0f
        if ((cfg.dance || forceDance) && pose == 0 && speed < 0.35f) {
            val omega = sqrt(v2 / max(osc2, 1e-6f)).coerceIn(3f, 20f)
            dPhase = atan2(osc, vyS / omega)
            dance = ((sqrt(osc2 * 2f) - 0.03f) / 0.05f).coerceIn(0f, 1f)
        }

        var hip = V3.ZERO
        val feet = arrayOf(V3.ZERO, V3.ZERO)
        val kneeOv = arrayOfNulls<V3>(2)
        var lieRot: V3? = null
        var spinYaw = 0f
        val lieH = fwdOf(lieYaw); val lieR = rightOf(lieYaw)

        when (pose) {
            1 -> { // chair sit
                hip = V3(head.x - fwd.x * 0.10f * s, max(head.y - 0.62f * s + cfg.poseHip, 0.2f), head.z - fwd.z * 0.10f * s)
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val knee = hip + right * (side * 0.10f * s * cfg.poseSpread) + fwd * (0.42f * s * cfg.poseLeg)
                    kneeOv[i] = knee
                    feet[i] = V3(knee.x + fwd.x * 0.05f * s, 0.05f, knee.z + fwd.z * 0.05f * s)
                }
            }
            2 -> { // cross legged
                hip = V3(head.x - fwd.x * 0.05f * s, max(head.y - 0.60f * s + cfg.poseHip, 0.12f), head.z - fwd.z * 0.05f * s)
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val k0 = hip + fwd * (0.20f * s * cfg.poseLeg) + right * (side * 0.30f * s * cfg.poseSpread)
                    kneeOv[i] = V3(k0.x, 0.10f, k0.z)
                    val f0 = hip + fwd * (0.20f * s * cfg.poseLeg) - right * (side * 0.10f * s * cfg.poseSpread)
                    feet[i] = V3(f0.x, 0.06f, f0.z)
                }
            }
            3 -> { // kneel
                hip = V3(head.x - fwd.x * 0.05f * s, max(head.y - 0.58f * s + cfg.poseHip, 0.2f), head.z - fwd.z * 0.05f * s)
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val k0 = hip + fwd * (0.12f * s * cfg.poseLeg) + right * (side * 0.10f * s * cfg.poseSpread)
                    kneeOv[i] = V3(k0.x, 0.06f, k0.z)
                    val f0 = hip - fwd * (0.22f * s * cfg.poseLeg) + right * (side * 0.10f * s * cfg.poseSpread)
                    feet[i] = V3(f0.x, 0.06f, f0.z)
                }
            }
            4, 5, 6 -> { // lying. The axis is captured when the pose is picked.
                lieRot = when (pose) {
                    4 -> V3(-90f, lieYaw + 180f, 0f)
                    5 -> V3(0f, lieYaw + 90f, 90f)
                    else -> V3(0f, lieYaw - 90f, -90f)
                }
                val hy = max(head.y - 0.05f, 0.08f)
                hip = V3(head.x - lieH.x * 0.55f * s, hy, head.z - lieH.z * 0.55f * s)
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val kp = hip - lieH * (0.40f * s * cfg.poseLeg) + lieR * (side * 0.06f * s * cfg.poseSpread)
                    kneeOv[i] = V3(kp.x, hy + 0.08f, kp.z)
                    val fp = hip - lieH * (0.85f * s * cfg.poseLeg) + lieR * (side * 0.08f * s * cfg.poseSpread)
                    feet[i] = V3(fp.x, max(hy - 0.03f, 0.05f), fp.z)
                }
            }
            else -> { // standing / walking
                val hip0 = V3(head.x - fwd.x * 0.07f * s, (head.y * 0.545f).coerceAtLeast(0.12f), head.z - fwd.z * 0.07f * s)
                hip = hip0
                if (dance > 0f) {
                    hip = hip0 + right * (sin(dPhase) * 0.04f * s * dance) - V3(0f, 0.025f * s * dance * (1f + cos(2f * dPhase)) * 0.5f, 0f)
                }
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val ideal = V3(hip0.x + right.x * side * stanceW, 0f, hip0.z + right.z * side * stanceW)
                    if (stepping[i]) {
                        stepT[i] += dt * cfg.stepSpeed / 0.28f
                        if (stepT[i] >= 1f) { planted[i] = stepTo[i]; stepping[i] = false }
                    }
                    if (!stepping[i]) {
                        val d = (planted[i] - ideal).horiz().len()
                        val other = stepping[1 - i]
                        val tooFar = (hip0 - planted[i]).horiz().len() > legLen * 0.9f
                        val thr = 0.20f * s * cfg.stepLen
                        if ((d > thr && !other) || d > thr * 2.2f || tooFar) {
                            var lead = vel * (0.15f * cfg.stepLen)
                            if (lead.len() > 0.3f * cfg.stepLen) lead = lead.norm() * (0.3f * cfg.stepLen)
                            stepFrom[i] = planted[i]; stepTo[i] = ideal + lead
                            stepT[i] = 0f; stepping[i] = true
                        }
                    }
                    feet[i] = if (stepping[i]) {
                        val t = stepT[i].coerceIn(0f, 1f)
                        val p = lerp(stepFrom[i], stepTo[i], t)
                        V3(p.x, sin(t * PI.toFloat()) * 0.08f * s * cfg.footLift, p.z)
                    } else planted[i]
                }

                // gesture moves
                if (moveReq >= 0) {
                    moveKind = moveReq; moveSide = moveSideReq; moveT = 0f
                    moveDur = when (moveKind) { 0 -> 0.55f; 1 -> 0.7f; 2 -> 0.7f; else -> 0.5f }
                    moveReq = -1
                }
                if (moveKind >= 0) {
                    moveT += dt / moveDur
                    if (moveT >= 1f) moveKind = -1 else {
                        val t = moveT; val a = sin(t * PI.toFloat())
                        when (moveKind) {
                            0, 1 -> {
                                val sd = if (moveSide == 0) -1f else 1f
                                val reachF = if (moveKind == 0) 0.55f else 0.72f
                                val upY = if (moveKind == 0) 0.35f else 0.78f
                                val tgt = V3(hip0.x + right.x * sd * stanceW + fwd.x * reachF * s, upY * s, hip0.z + right.z * sd * stanceW + fwd.z * reachF * s)
                                feet[moveSide] = lerp(feet[moveSide], tgt, a)
                            }
                            2 -> {
                                for (i in 0..1) feet[i] = feet[i] + V3(0f, 0.12f * s * a, 0f)
                                spinYaw = 360f * (t * t * (3f - 2f * t))
                            }
                            3 -> {
                                val y = if (t < 0.6f) 0.3f * s * (t / 0.6f) else 0.3f * s * (1f - (t - 0.6f) / 0.1f).coerceAtLeast(0f)
                                feet[moveSide] = feet[moveSide] + V3(0f, y, 0f)
                            }
                        }
                    }
                }
                if (System.currentTimeMillis() < crossUntil) {
                    val c = (feet[0] + feet[1]) * 0.5f
                    feet[0] = c + right * (0.03f * s) - fwd * (0.05f * s)
                    feet[1] = c - right * (0.03f * s) + fwd * (0.05f * s)
                }
                if (dance > 0f) {
                    feet[0] = feet[0] + V3(0f, max(0f, sin(dPhase)) * 0.05f * s * dance, 0f)
                    feet[1] = feet[1] + V3(0f, max(0f, -sin(dPhase)) * 0.05f * s * dance, 0f)
                }
                for (i in 0..1) {
                    val dy = hip.y - feet[i].y
                    val maxH = sqrt(((0.98f * legLen) * (0.98f * legLen) - dy * dy).coerceAtLeast(0f))
                    val hv = (feet[i] - hip).horiz()
                    if (hv.len() > maxH) { val p = hip.horiz() + hv.norm() * maxH; feet[i] = V3(p.x, feet[i].y, p.z) }
                }
            }
        }

        val outYaw = bodyYaw + spinYaw
        // Inclinação: o quanto a cabeça está à frente do centro dos pés (e não à frente do quadril, que é
        // derivado da própria cabeça e dava sempre ~6 graus fixos).
        val leanTarget = if (lying || pose != 0) 0f else {
            val center = (feet[0] + feet[1]) * 0.5f
            val off = (head - center).horiz().dot(fwd) - 0.07f * s
            val a = atan2(off, (head.y - hip.y).coerceAtLeast(0.2f)) * (180f / PI.toFloat())
            val dz = (if (abs(a) < 2f) 0f else a - (if (a > 0) 2f else -2f)).coerceIn(-25f, 35f)
            // andando, o pé fica atrás da cabeça por causa dos passos: não é inclinação de verdade
            if (speed > 0.3f) 4f * (speed / 1.2f).coerceAtMost(1f) else dz
        }
        leanS += (leanTarget - leanS) * (1f - exp(-dt * 6f))
        val leanDeg = leanS

        // peito reage à proximidade das mãos (mãos juntas = encolhe pra frente, braços abertos = abre pra trás)
        var close = 0f
        if (lh != null && rh != null) {
            val d = (lh - rh).len()
            close = ((0.5f * s - d) / (0.4f * s)).coerceIn(0f, 1f)
        }
        chestK += (close - chestK) * (1f - exp(-dt * 6f))
        val react = if (lying) 0f else cfg.chestReact * chestK

        val pos = Array(8) { V3.ZERO }
        val rot = Array(8) { V3.ZERO }
        pos[0] = hip; rot[0] = lieRot ?: V3(leanDeg * 0.5f * cfg.lean, outYaw, 0f)
        pos[1] = feet[0]; rot[1] = lieRot ?: V3(0f, outYaw - 4f, 0f)
        pos[2] = feet[1]; rot[2] = lieRot ?: V3(0f, outYaw + 4f, 0f)
        pos[3] = lerp(hip, head, 0.62f) + fwd * (0.04f * s * react)
        rot[3] = lieRot ?: V3(leanDeg * cfg.lean + 12f * react, outYaw, 0f)

        for (i in 0..1) {
            val side = if (i == 0) -1f else 1f
            val hipJoint = hip + right * (side * 0.09f * s)
            // perna esticada pra frente (chute): o joelho dobra pra cima em vez de oscilar
            val w = ((feet[i] - hipJoint).norm().dot(fwd) * 2f).coerceIn(0f, 1f)
            val pole = ((fwd + right * (side * 0.15f)) * (1f - w) + V3(0f, 1f, 0f) * w).norm()
            pos[4 + i] = kneeOv[i] ?: twoBone(hipJoint, feet[i], legLen / 2f, legLen / 2f, pole)
            rot[4 + i] = lieRot ?: V3(0f, outYaw, 0f)
        }

        val ua = 0.186f * cfg.height; val fa = 0.146f * cfg.height
        for (i in 0..1) {
            val side = if (i == 0) -1f else 1f
            val hand = if (i == 0) lh else rh
            val neck: V3; val sideV: V3
            if (lying) { neck = head - lieH * (0.20f * s); sideV = lieR }
            else {
                val lr = leanDeg * (PI.toFloat() / 180f)
                neck = head - (fwd * sin(lr) + V3(0f, cos(lr), 0f)) * (0.19f * s); sideV = right
            }
            var shoulder = neck + sideV * (side * 0.19f * s)
            if (hand != null) {
                val reach = (ua + fa) * 0.98f
                val gap = (hand - shoulder).len() - reach
                if (gap > 0f) shoulder = shoulder + (hand - shoulder).norm() * min(gap, 0.10f * s)
                val pole = (V3(0f, -1f, 0f) - fwd * 0.4f + sideV * (side * 0.5f)).norm()
                pos[6 + i] = twoBone(shoulder, hand, ua, fa, pole)
            } else pos[6 + i] = shoulder - V3(0f, ua, 0f)
            rot[6 + i] = lieRot ?: V3(0f, outYaw, 0f)
        }

        if (spinYaw != 0f) for (i in intArrayOf(1, 2, 4, 5)) pos[i] = hip + Rig.yawRotate(pos[i] - hip, spinYaw)

        for (j in 0 until 4) {
            val i = 4 + j
            if (prevMidOk) {
                val d = pos[i] - prevMid[j]
                val maxD = 6f * dt
                if (d.len() > maxD) pos[i] = prevMid[j] + d.norm() * maxD
            }
            prevMid[j] = pos[i]
        }
        prevMidOk = true

        // lock body: freeze hips, feet and knees
        if (lockRequest == 1) {
            for (i in intArrayOf(0, 1, 2, 4, 5)) { lockPos[i] = pos[i]; lockRot[i] = rot[i] }
            lockHead = head; locked = true; lockRequest = 0
        } else if (lockRequest == 2) { locked = false; lockRequest = 0 }
        if (locked) {
            if ((head - lockHead).horiz().len() > cfg.lockDist) locked = false
            else for (i in intArrayOf(0, 1, 2, 4, 5)) { pos[i] = lockPos[i]; rot[i] = lockRot[i] }
        }

        for (i in 0 until 8) rot[i] = V3(rot[i].x, angDiff(rot[i].y, 0f), rot[i].z)
        val crouch = head.y < 0.70f * 0.93f * cfg.height
        return Frame(pos, rot, speed, leanDeg, crouch, dance, pose)
    }
}
