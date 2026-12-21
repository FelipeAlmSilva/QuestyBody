package dev.felpipi.questfbt

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Hand offsets relative to the head: x right, y up, z forward (meters). */
class Hands(val l: V3, val r: V3) {
    companion object {
        val NEUTRAL = Hands(V3(-0.22f, -0.65f, 0.12f), V3(0.22f, -0.65f, 0.12f))
        val TPOSE = Hands(V3(-0.62f, -0.20f, 0.05f), V3(0.62f, -0.20f, 0.05f))
        val FORWARD = Hands(V3(-0.15f, -0.25f, 0.55f), V3(0.15f, -0.25f, 0.55f))
        val TOGETHER = Hands(V3(-0.08f, -0.35f, 0.35f), V3(0.08f, -0.35f, 0.35f))
        val UP = Hands(V3(-0.20f, 0.25f, 0.10f), V3(0.20f, 0.25f, 0.10f))
        val NAMES = listOf("Neutro", "T-pose", "Braços à frente", "Mãos juntas", "Mãos pra cima")
        val ALL = listOf(NEUTRAL, TPOSE, FORWARD, TOGETHER, UP)
        fun mix(a: Hands, b: Hands, t: Float) = Hands(lerp(a.l, b.l, t), lerp(a.r, b.r, t))
    }
}

class Key(val t: Float, val head: V3, val yaw: Float, val hands: Hands = Hands.NEUTRAL, val bodyYaw: Float? = null)
class Ev(val t: Float, val move: Int, val side: Int)
/** O que o cenário deve provar. yaw em graus; o corpo é comparado com finalYaw (ou 0). */
class Expect(val finalYaw: Float? = null, val yawTol: Float = 8f, val maxYawDev: Float? = null, val maxSteps: Int? = null, val symmetric: Boolean = false)

class Scenario(val name: String, val keys: List<Key>, val uiPose: Int = 0, val events: List<Ev> = emptyList(), val dance: Boolean = false, val poseAt: Float = 0f, val expect: Expect? = null) {
    val duration get() = keys.last().t
}

object Scenarios {
    fun build(eye: Float): List<Scenario> {
        val e = eye
        fun k(t: Float, x: Float, y: Float, z: Float, yaw: Float = 0f, h: Hands = Hands.NEUTRAL) = Key(t, V3(x, y, z), yaw, h)
        // só a cabeça gira: as mãos (bodyYaw) ficam onde estão
        fun kb(t: Float, y: Float, yaw: Float) = Key(t, V3(0f, y, 0f), yaw, Hands.NEUTRAL, 0f)
        val list = ArrayList<Scenario>()
        list += Scenario("Em pé parado", listOf(k(0f, 0f, e, 0f), k(6f, 0f, e, 0f)))
        list += Scenario("Andar 3 m pra frente", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(4f, 0f, e, 3f), k(5.5f, 0f, e, 3f)))
        list += Scenario("Andar de costas 2 m", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(3.5f, 0f, e, -2f), k(5f, 0f, e, -2f)))
        list += Scenario("Andar de lado 2 m", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(3.5f, 2f, e, 0f), k(5f, 2f, e, 0f)))
        list += Scenario("Andar fazendo curva", listOf(k(0f, 0f, e, 0f, 0f), k(1f, 0f, e, 0f, 0f), k(3f, 1f, e, 1.5f, 90f), k(5f, 3f, e, 2f, 90f), k(6f, 3f, e, 2f, 90f)))
        list += Scenario("Girar no lugar 180°", listOf(k(0f, 0f, e, 0f, 0f), k(1f, 0f, e, 0f, 0f), k(3f, 0f, e, 0f, 180f), k(5f, 0f, e, 0f, 180f)))
        list += Scenario("Agachar e levantar", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.55f * e, 0f), k(3.2f, 0f, 0.55f * e, 0f), k(4.2f, 0f, e, 0f), k(5.5f, 0f, e, 0f)))
        list += Scenario("Inclinar pra frente (amarrar o sapato)", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.8f * e, 0.35f), k(4f, 0f, 0.8f * e, 0.35f), k(5f, 0f, e, 0f), k(6f, 0f, e, 0f)), expect = Expect(maxSteps = 0))
        list += Scenario("Parar depois de andar (pés simétricos)", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(3f, 0f, e, 2f), k(8f, 0f, e, 2f)), expect = Expect(symmetric = true))
        list += Scenario("Olhar pros lados em pé (mãos paradas)", listOf(kb(0f, e, 0f), kb(1f, e, 0f), kb(2f, e, 80f), kb(3.5f, e, 80f), kb(5f, e, -80f), kb(6.5f, e, -80f), kb(8f, e, 0f), kb(11f, e, 0f)), expect = Expect(finalYaw = 0f, yawTol = 6f, maxYawDev = 15f))
        list += Scenario("Olhar pros lados sentado no chão (mãos paradas)", listOf(kb(0f, e, 0f), kb(1f, e, 0f), kb(2f, 0.48f * e, 0f), kb(3f, 0.48f * e, 0f), kb(4f, 0.48f * e, 80f), kb(5.5f, 0.48f * e, 80f), kb(7f, 0.48f * e, -80f), kb(8.5f, 0.48f * e, -80f), kb(10f, 0.48f * e, 0f), kb(13f, 0.48f * e, 0f)), uiPose = 2, poseAt = 1.8f, expect = Expect(finalYaw = 0f, yawTol = 6f, maxYawDev = 15f))
        list += Scenario("Olhar pros lados sentado na cadeira (mãos paradas)", listOf(kb(0f, e, 0f), kb(1f, e, 0f), kb(2f, 0.70f * e, 0f), kb(3f, 0.70f * e, 0f), kb(4f, 0.70f * e, 80f), kb(5.5f, 0.70f * e, 80f), kb(7f, 0.70f * e, -80f), kb(8.5f, 0.70f * e, -80f), kb(10f, 0.70f * e, 0f), kb(13f, 0.70f * e, 0f)), uiPose = 1, poseAt = 1.8f, expect = Expect(finalYaw = 0f, yawTol = 6f, maxYawDev = 15f))
        list += Scenario("T-pose (calibração)", listOf(k(0f, 0f, e, 0f, 0f, Hands.TPOSE), k(5f, 0f, e, 0f, 0f, Hands.TPOSE)))
        list += Scenario("Mãos juntas à frente", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, e, 0f, 0f, Hands.TOGETHER), k(5f, 0f, e, 0f, 0f, Hands.TOGETHER)))
        list += Scenario("Braços pra cima", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, e, 0f, 0f, Hands.UP), k(5f, 0f, e, 0f, 0f, Hands.UP)))
        list += Scenario("Pose: sentar (cadeira)", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.70f * e, 0f), k(6f, 0f, 0.70f * e, 0f)), uiPose = 1, poseAt = 1.8f)
        list += Scenario("Pose: pernas cruzadas", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.48f * e, 0f), k(6f, 0f, 0.48f * e, 0f)), uiPose = 2, poseAt = 1.8f)
        list += Scenario("Pose: ajoelhar", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.72f * e, 0f), k(6f, 0f, 0.72f * e, 0f)), uiPose = 3, poseAt = 1.8f)
        list += Scenario("Pose: deitar de costas", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2.5f, 0f, 0.12f * e, 0f), k(6f, 0f, 0.12f * e, 0f)), uiPose = 4, poseAt = 1.0f)
        list += Scenario("Pose: deitar lado esquerdo", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2.5f, 0f, 0.14f * e, 0f), k(6f, 0f, 0.14f * e, 0f)), uiPose = 5, poseAt = 1.0f)
        list += Scenario("Pose: deitar lado direito", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2.5f, 0f, 0.14f * e, 0f), k(6f, 0f, 0.14f * e, 0f)), uiPose = 6, poseAt = 1.0f)
        list += Scenario("Automático: sentar sozinho", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.70f * e, 0f), k(8f, 0f, 0.70f * e, 0f)))
        list += Scenario("Automático: sentar no chão sozinho", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2f, 0f, 0.48f * e, 0f), k(8f, 0f, 0.48f * e, 0f)))
        list += Scenario("Automático: deitar sozinho", listOf(k(0f, 0f, e, 0f), k(1f, 0f, e, 0f), k(2.5f, 0f, 0.12f * e, 0f), k(9f, 0f, 0.12f * e, 0f)))
        list += Scenario("Chute (mão dir.)", listOf(k(0f, 0f, e, 0f), k(5f, 0f, e, 0f)), events = listOf(Ev(1.5f, 0, 1)))
        list += Scenario("Chute alto (mão esq.)", listOf(k(0f, 0f, e, 0f), k(5f, 0f, e, 0f)), events = listOf(Ev(1.5f, 1, 0)))
        list += Scenario("Pulo girando", listOf(k(0f, 0f, e, 0f), k(5f, 0f, e, 0f)), events = listOf(Ev(1.5f, 2, 1)))
        list += Scenario("Pisão", listOf(k(0f, 0f, e, 0f), k(5f, 0f, e, 0f)), events = listOf(Ev(1.5f, 3, 1)))
        val bob = ArrayList<Key>()
        for (i in 0..80) { val t = i * 0.1f; bob.add(k(t, 0f, e + 0.04f * sin(2f * PI.toFloat() * 2f * t), 0f)) }
        list += Scenario("Dança (balançar a cabeça)", bob, dance = true)
        return list
    }
}

/** Manual controls: the visualizer drives these with sliders and hold-to-walk buttons. */
class Manual {
    var headY = 1.56f
    var x = 0f; var z = 0f
    var yaw = 0f
    var hands: Hands = Hands.NEUTRAL
    var walk = 0f      // -1..1 forward/back
    var strafe = 0f    // -1..1 left/right
    var turn = 0f      // -1..1
    var pose = 0       // 0 automático, 1..6 pose fixa
}

/** Feeds fake head/hand poses into its own BodyEstimator, so poses can be tested without VRChat. */
class Sim(val est: BodyEstimator = BodyEstimator()) {
    val manual = Manual()
    var scenario: Scenario? = null
    var t = 0f
    var head = V3(0f, 1.56f, 0f); var yaw = 0f
    var lh: V3? = null; var rh: V3? = null
    var finished = false
    private var handYaw = 0f
    private var curL = Hands.NEUTRAL.l
    private var curR = Hands.NEUTRAL.r
    var frame: Frame? = null
    val monitor = SanityMonitor()
    var checks: List<Check> = emptyList()

    fun start(sc: Scenario) {
        scenario = sc; t = 0f; finished = false
        est.forceDance = sc.dance
        est.poseOverride = if (sc.poseAt <= 0f) sc.uiPose else 0
        est.resetRequested = true
        monitor.reset()
    }

    fun stopScenario() {
        val sc = scenario
        scenario = null; finished = false; est.forceDance = false; est.poseOverride = manual.pose
        // hand control back to the manual state at the scenario's last pose
        if (sc != null) { manual.headY = head.y; manual.x = head.x; manual.z = head.z; manual.yaw = yaw }
    }

    private fun handsAt(h: Hands, base: V3, yawDeg: Float): Pair<V3, V3> =
        Pair(base + Rig.yawRotate(h.l, yawDeg), base + Rig.yawRotate(h.r, yawDeg))

    fun step(dt: Float): Frame {
        val sc = scenario
        var hands = manual.hands
        if (sc != null) {
            val prevT = t
            t += dt
            val ks = sc.keys
            var i = 0
            while (i < ks.size - 2 && t > ks[i + 1].t) i++
            val a = ks[i]; val b = ks[minOf(i + 1, ks.size - 1)]
            val u = if (b.t > a.t) ((t - a.t) / (b.t - a.t)).coerceIn(0f, 1f) else 1f
            head = lerp(a.head, b.head, u); yaw = a.yaw + (b.yaw - a.yaw) * u
            val ya = a.bodyYaw ?: a.yaw; val yb = b.bodyYaw ?: b.yaw
            handYaw = ya + (yb - ya) * u
            hands = Hands.mix(a.hands, b.hands, u)
            for (e in sc.events) if (e.t > prevT && e.t <= t) est.triggerMove(e.move, e.side)
            if (sc.poseAt > 0f) est.poseOverride = if (t >= sc.poseAt) sc.uiPose else 0
            if (t >= sc.duration) finished = true
        } else {
            val m = manual
            yaw += m.turn * 120f * dt
            val fwd = Rig.yawRotate(V3(0f, 0f, 1f), yaw)
            val right = Rig.yawRotate(V3(1f, 0f, 0f), yaw)
            m.x += (fwd.x * m.walk + right.x * m.strafe) * 1.3f * dt
            m.z += (fwd.z * m.walk + right.z * m.strafe) * 1.3f * dt
            m.yaw = yaw; handYaw = yaw
            head = V3(m.x, m.headY, m.z)
            est.poseOverride = m.pose
        }
        if (sc != null) { curL = hands.l; curR = hands.r }
        else {
            val step = 2.5f * dt
            fun toward(a: V3, b: V3): V3 { val d = b - a; val l = d.len(); return if (l <= step) b else a + d * (step / l) }
            curL = toward(curL, hands.l); curR = toward(curR, hands.r)
        }
        val hp = handsAt(Hands(curL, curR), head, handYaw)
        lh = hp.first; rh = hp.second
        val f = est.update(head, yaw, lh, rh, dt)
        frame = f
        checks = monitor.run(f, head, lh, rh, Shared.cfg)
        return f
    }
}

class Result(val fails: LinkedHashMap<String, MutableList<String>>, val poses: Set<Int>, val steps: Int, val notes: List<String>) {
    val ok get() = fails.isEmpty() && notes.isEmpty()
}

/** Roda um cenário inteiro e confere as verificações por frame e o que o cenário promete (Expect). */
object Runner {
    fun run(sc: Scenario, dt: Float, onFrame: ((Sim, Frame) -> Unit)? = null): Result {
        val sim = Sim()
        sim.start(sc)
        val fails = LinkedHashMap<String, MutableList<String>>()
        val poses = LinkedHashSet<Int>()
        var steps = 0; var pl = false; var pr = false
        var maxDev = 0f
        var last: Frame? = null
        val ex = sc.expect
        while (sim.t < sc.duration + 0.5f) {
            val f = sim.step(dt)
            last = f; poses.add(f.pose)
            for (c in sim.checks) if (!c.ok) fails.getOrPut(c.name) { ArrayList() }.add("t=%.2f %s".format(sim.t, c.detail))
            if (f.pose == 0) {
                val l = f.pos[1].y > 0.02f; val r = f.pos[2].y > 0.02f
                if (l && !pl) steps++
                if (r && !pr) steps++
                pl = l; pr = r
            }
            if (ex != null) maxDev = kotlin.math.max(maxDev, kotlin.math.abs(angDiff(f.rot[0].y, ex.finalYaw ?: 0f)))
            onFrame?.invoke(sim, f)
        }
        val notes = ArrayList<String>()
        val f = last
        if (ex != null && f != null) {
            ex.finalYaw?.let { v ->
                val d = kotlin.math.abs(angDiff(f.rot[0].y, v))
                if (d > ex.yawTol) notes.add("Corpo terminou em ${f.rot[0].y.toInt()}° (esperado $v° ± ${ex.yawTol.toInt()}°)")
            }
            ex.maxYawDev?.let { if (maxDev > it) notes.add("Corpo girou até ${maxDev.toInt()}° junto com a cabeça (máximo ${it.toInt()}°)") }
            ex.maxSteps?.let { if (steps > it) notes.add("Deu $steps passos (máximo $it)") }
            if (ex.symmetric) {
                val fw = Rig.yawRotate(V3(0f, 0f, 1f), f.rot[0].y)
                val d = kotlin.math.abs((f.pos[1] - f.pos[2]).dot(fw))
                if (d > 0.06f) notes.add("Um pé ficou ${"%.2f".format(d)} m à frente do outro")
            }
        }
        return Result(fails, poses, steps, notes)
    }
}
