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
    val speed: Float, val lean: Float, val crouch: Boolean, val dancing: Float, val pose: Int,
    val blend: Float = 0f   // > 0 enquanto suaviza a troca de pose (a geometria é intermediária de propósito)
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
    private var turnT = 0f
    private var idleT = 0f
    private var blendT = 1f
    private var blendOk = false
    private val blendFromPos = Array(8) { V3.ZERO }
    private val blendFromRot = Array(8) { V3.ZERO }
    private var lastPos: Array<V3>? = null
    private var lastRot: Array<V3>? = null
    private val slide = FloatArray(2)
    private val elbowPole = arrayOf(V3.ZERO, V3.ZERO)
    private var stillT = 0f
    private var autoPose = 0

    private val lockPos = Array(8) { V3.ZERO }
    private val lockRot = Array(8) { V3.ZERO }
    private var lockHead = V3.ZERO

    private fun fwdOf(yaw: Float): V3 { val r = yaw * (PI.toFloat() / 180f); return V3(sin(r), 0f, cos(r)) }
    private fun rightOf(yaw: Float): V3 { val r = yaw * (PI.toFloat() / 180f); return V3(cos(r), 0f, -sin(r)) }

    private fun sstep(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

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
            // cabeça bem à frente dos pés = inclinado (amarrando o sapato), não sentado
            val ahead = ((head - (planted[0] + planted[1]) * 0.5f).horiz()).dot(fwdOf(bodyYaw))
            val leaning = ahead > 0.30f * s
            val cand = when { r < 0.25f -> 4; leaning -> 0; r < 0.62f && r >= 0.38f -> 2; r < 0.86f && r >= 0.62f -> 1; else -> 0 }
            val need = if (cand == 1) 0.5f else 0.9f   // sentar é rápido; agachado vs. no chão precisa de mais certeza
            if (stillT > need && cand != 0 && cand != autoPose && !(autoPose == 4 && r >= 0.25f && r < 0.38f)) autoPose = cand
        } else { autoPose = 0; stillT = 0f }
        val pose = if (userPose != 0) userPose else autoPose
        val lying = pose in 4..6

        if (pose != lastPose) {
            if (lying) lieYaw = goodYaw
            prevMidOk = false
            if (pose == 0) plant(head, s, stanceW)
            val lp = lastPos; val lr = lastRot
            if (cfg.smoothPoses && lp != null && lr != null) {
                for (i in 0 until 8) { blendFromPos[i] = lp[i]; blendFromRot[i] = lr[i] }
                blendT = 0f; blendOk = true
            }
            lastPose = pose
        }

        if (!lying) {
            val sitting = pose in 1..3
            val r2d = 180f / PI.toFloat()
            // 1) mãos abaixo da cabeça e afastadas: a linha entre elas mostra pra onde o tronco aponta.
            //    Se só a cabeça gira, as mãos ficam e o corpo fica (e volta sozinho se tinha saído do lugar).
            if (lh != null && rh != null) {
                val dv = (rh - lh).horiz(); val len = dv.len()
                if (len > 0.25f * s && len < 1.1f * s && max(lh.y, rh.y) < head.y - 0.15f * s) {
                    val dd = angDiff(atan2(-dv.z, dv.x) * r2d, bodyYaw)
                    if (abs(dd) < 40f) bodyYaw += dd * (1f - exp(-dt * (if (sitting) 5f else 3f)))
                }
            }
            // 2) virada de verdade: cabeça longe do corpo por um bom tempo
            val diff = angDiff(headYaw, bodyYaw)
            if (abs(diff) > (if (sitting) 100f else 70f)) turnT += dt else turnT = max(0f, turnT - dt * 2f)
            if (turnT > 0.8f) bodyYaw += (diff - (if (diff > 0) 45f else -45f)) * (1f - exp(-dt * 2.5f))
            // 3) andando, o corpo aponta pra onde anda
            if (pose == 0 && speed > 0.4f) {
                val moveYaw = atan2(vel.x, vel.z) * (180f / PI.toFloat())
                if (abs(angDiff(moveYaw, headYaw)) < 100f) bodyYaw += angDiff(moveYaw, bodyYaw) * (1f - exp(-dt * 4f))
            }
        }
        if (!lying && head.y > 0.6f * 0.93f * cfg.height) goodYaw = bodyYaw
        val fwd = fwdOf(bodyYaw); val right = rightOf(bodyYaw)

        // O ponto da cabeça fica nos olhos, ~9 cm à frente do pescoço. O quadril sai do pescoço, não dos olhos,
        // senão girar a cabeça arrastaria o corpo junto.
        val hf = fwdOf(headYaw)
        val neckXZ = V3(head.x - hf.x * 0.09f * s, 0f, head.z - hf.z * 0.09f * s)
        idleT = if (speed < 0.12f && abs(vyS) < 0.1f) idleT + dt else 0f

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
                hip = V3(neckXZ.x - fwd.x * 0.02f * s, max(head.y - 0.62f * s + cfg.poseHip, 0.2f), neckXZ.z - fwd.z * 0.02f * s)
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val knee = hip + right * (side * 0.10f * s * cfg.poseSpread) + fwd * (0.42f * s * cfg.poseLeg)
                    kneeOv[i] = knee
                    feet[i] = V3(knee.x + fwd.x * 0.05f * s, 0.05f, knee.z + fwd.z * 0.05f * s)
                }
            }
            2 -> { // cross legged
                hip = V3(neckXZ.x + fwd.x * 0.02f * s, max(head.y - 0.60f * s + cfg.poseHip, 0.12f), neckXZ.z + fwd.z * 0.02f * s)
                for (i in 0..1) {
                    val side = if (i == 0) -1f else 1f
                    val k0 = hip + fwd * (0.22f * s * cfg.poseLeg) + right * (side * 0.30f * s * cfg.poseSpread)
                    kneeOv[i] = V3(k0.x, 0.12f, k0.z)
                    // tornozelos passam do centro: o pé esquerdo fica do lado direito e vice-versa, um por cima do outro
                    val f0 = hip + fwd * (0.15f * s * cfg.poseLeg) - right * (side * 0.16f * s * cfg.poseSpread)
                    feet[i] = V3(f0.x, if (i == 0) 0.09f else 0.17f, f0.z)
                }
            }
            3 -> { // kneel
                hip = V3(neckXZ.x + fwd.x * 0.02f * s, max(head.y - 0.58f * s + cfg.poseHip, 0.2f), neckXZ.z + fwd.z * 0.02f * s)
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
                // Quadril entre os pés e o pescoço: até ~40 cm de inclinação ele só acompanha 40%, então dá pra
                // se inclinar sem dar passo. Passou disso, ele vai junto e os pés andam.
                val sup0 = if (stepping[0]) stepTo[0] else planted[0]
                val sup1 = if (stepping[1]) stepTo[1] else planted[1]
                val cen = (sup0 + sup1) * 0.5f
                val offv = (neckXZ - cen).horiz()
                val range = 0.40f * s
                val anch = if (offv.len() <= range) cen + offv * 0.4f else neckXZ - offv.norm() * (range * 0.6f)
                val hxz = lerp(anch, neckXZ, sstep(0.35f, 0.8f, speed))   // andando, o quadril fica sob o pescoço
                val hip0 = V3(hxz.x, (head.y * 0.545f).coerceAtLeast(0.12f), hxz.z)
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

                // parado: se um pé ficou à frente do outro, acerta um de cada vez (sem mexer no centro dos pés)
                if (idleT > 0.6f && !stepping[0] && !stepping[1]) {
                    val c = (planted[0] + planted[1]) * 0.5f
                    val sy0 = c - right * stanceW; val sy1 = c + right * stanceW
                    val e0 = (planted[0] - sy0).horiz().len(); val e1 = (planted[1] - sy1).horiz().len()
                    val idx = if (e0 >= e1) 0 else 1
                    if (max(e0, e1) > 0.015f * s) {
                        stepFrom[idx] = planted[idx]; stepTo[idx] = if (idx == 0) sy0 else sy1
                        stepT[idx] = 0f; stepping[idx] = true
                    }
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
                val total = ua + fa
                // o ombro acompanha a mão quando ela passa do alcance, mas devagar (antes dava um tranco)
                val gap = (hand - shoulder).len() - total * 0.98f
                slide[i] += ((if (gap > 0f) min(gap, 0.10f * s) else 0f) - slide[i]) * (1f - exp(-dt * 10f))
                if (slide[i] > 0.001f) shoulder = shoulder + (hand - shoulder).norm() * slide[i]
                val toHand = hand - shoulder
                val d = toHand.len(); val axis = toHand.norm()
                val ratio = d / total
                // braço esticado (T-pose) ou pendurado relaxado: o cotovelo fica na linha ombro-mão
                // braço aberto na horizontal (T-pose de calibração) também é reto, mesmo sem estar 100% esticado
                val horiz = 1f - sstep(0.2f, 0.5f, abs(axis.y))
                val tpose = sstep(0.75f, 0.92f, axis.dot(sideV * side)) * horiz * sstep(0.55f, 0.7f, ratio)
                val straight = max(max(sstep(0.80f, 0.97f, ratio), sstep(0.75f, 0.95f, -axis.y) * sstep(0.55f, 0.85f, ratio)), tpose)
                val sc = if (d < total) 1f + ((d * 1.01f / total).coerceAtMost(1f) - 1f) * straight else 1f
                val rawPole = (V3(0f, -0.7f, 0f) - fwd * 0.6f + sideV * (side * 0.4f)).norm()
                val prevP = elbowPole[i]
                elbowPole[i] = if (prevP.len() < 0.01f) rawPole else lerp(prevP, rawPole, 1f - exp(-dt * 12f)).norm()
                pos[6 + i] = twoBone(shoulder, hand, ua * sc, fa * sc, elbowPole[i])
            } else pos[6 + i] = shoulder - V3(0f, ua, 0f)
            rot[6 + i] = lieRot ?: V3(0f, outYaw, 0f)
        }

        if (spinYaw != 0f) for (i in intArrayOf(1, 2, 4, 5)) pos[i] = hip + Rig.yawRotate(pos[i] - hip, spinYaw)

        for (j in 0 until 4) {
            val i = 4 + j
            if (prevMidOk) {
                val d = pos[i] - prevMid[j]
                val maxD = (if (j >= 2) 3.5f else 6f) * dt
                if (d.len() > maxD) pos[i] = prevMid[j] + d.norm() * maxD
            }
            prevMid[j] = pos[i]
        }
        prevMidOk = true

        if (blendOk && blendT < 1f) {
            blendT = min(1f, blendT + dt / max(0.05f, cfg.poseBlend))
            val e = blendT * blendT * (3f - 2f * blendT)
            for (i in 0 until 8) {
                pos[i] = lerp(blendFromPos[i], pos[i], e)
                val a = blendFromRot[i]; val b = rot[i]
                rot[i] = V3(a.x + angDiff(b.x, a.x) * e, a.y + angDiff(b.y, a.y) * e, a.z + angDiff(b.z, a.z) * e)
            }
        }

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
        lastPos = pos.copyOf(); lastRot = rot.copyOf()
        val crouch = head.y < 0.70f * 0.93f * cfg.height
        return Frame(pos, rot, speed, leanDeg, crouch, dance, pose, if (blendOk && blendT < 1f) 1f else 0f)
    }
}
