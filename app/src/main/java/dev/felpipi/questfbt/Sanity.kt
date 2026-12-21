package dev.felpipi.questfbt

import kotlin.math.max

class Check(val name: String, val ok: Boolean, val detail: String = "")

/** Automatic checks on one frame. They catch impossible bodies without needing VRChat open. */
object Sanity {
    private fun fin(v: V3) = v.x.isFinite() && v.y.isFinite() && v.z.isFinite()
    private fun f2(x: Float) = "%.2f".format(x)

    fun run(f: Frame, head: V3, lh: V3?, rh: V3?, cfg: Cfg): List<Check> {
        val out = ArrayList<Check>()
        val legLen = 0.53f * cfg.height
        val lying = f.pose in 4..6

        val finite = f.pos.all { fin(it) } && f.rot.all { fin(it) }
        out += Check("Valores válidos (sem NaN)", finite)
        if (!finite) return out

        val hip = f.pos[0]; val chest = f.pos[3]
        val footL = f.pos[1]; val footR = f.pos[2]

        out += Check("Pés não atravessam o chão", footL.y >= -0.01f && footR.y >= -0.01f, "y ${f2(footL.y)} / ${f2(footR.y)}")

        if (f.blend > 0f) return out   // trocando de pose: o resto da geometria é intermediária de propósito

        val reach = max((hip - footL).len(), (hip - footR).len())
        out += Check("Pernas alcançáveis", reach <= legLen * 1.01f, "${f2(reach)} m de ${f2(legLen)} m")

        val dHead = (head - hip).len()
        out += Check("Distância cabeça–quadril plausível", dHead in (0.12f * cfg.height / 1.68f)..(0.95f * cfg.height), "${f2(dHead)} m")

        // the hip "up" axis must point to the head: validates the rotation convention in every pose
        val torso = (head - hip).norm()
        val hipUp = Rig.axes(f.rot[0]).up
        val chestUp = Rig.axes(f.rot[3]).up
        out += Check("Eixo do quadril aponta pra cabeça", hipUp.dot(torso) >= 0.75f, "alinhamento ${f2(hipUp.dot(torso))}")
        out += Check("Eixo do peito aponta pra cabeça", chestUp.dot(torso) >= 0.75f, "alinhamento ${f2(chestUp.dot(torso))}")

        if (lying) {
            val chestFwd = Rig.axes(f.rot[0]).fwd
            val ok = when (f.pose) {
                4 -> chestFwd.y >= 0.85f
                else -> kotlin.math.abs(chestFwd.y) <= 0.3f
            }
            out += Check("Peito voltado pro lado certo ao deitar", ok, "frente.y ${f2(chestFwd.y)}")
        } else {
            out += Check("Peito entre quadril e cabeça", chest.y > hip.y - 0.01f && chest.y < head.y + 0.01f, "peito ${f2(chest.y)} m")
            val fwd = Rig.yawRotate(V3(0f, 0f, 1f), f.rot[0].y)
            for (i in 0..1) {
                val knee = f.pos[4 + i]; val foot = f.pos[1 + i]
                val mid = (hip + foot) * 0.5f
                val fw = (knee - mid).dot(fwd)
                // chute: com o pé erguido o joelho dobra pra cima, então só checa com o pé perto do chão
                out += Check("Joelho ${if (i == 0) "E" else "D"} dobra pra frente", foot.y > 0.2f || fw >= -0.015f, "desvio ${f2(fw)}")
            }
            if (f.pose == 0 || f.pose == 1) {
                val right = Rig.yawRotate(V3(1f, 0f, 0f), f.rot[0].y)
                val side = (footL - footR).dot(right)
                out += Check("Pé esquerdo fica à esquerda", side <= 0.10f, "${f2(side)} m")
            }
        }
        return out
    }
}

/** Keeps the previous frame so it can flag teleports between two frames. */
class SanityMonitor {
    private var prev: Frame? = null
    var maxJump = 0f; private set

    fun run(f: Frame, head: V3, lh: V3?, rh: V3?, cfg: Cfg): List<Check> {
        val list = ArrayList(Sanity.run(f, head, lh, rh, cfg))
        val p = prev
        if (p != null && p.pose == f.pose) {
            var worst = 0f; var who = 0
            for (i in 0 until 8) { val d = (f.pos[i] - p.pos[i]).len(); if (d > worst) { worst = d; who = i } }
            maxJump = worst
            list += Check("Sem teletransporte entre frames", worst < 0.35f, "${Rig.NAMES[who]} ${"%.2f".format(worst)} m")
        }
        prev = f
        return list
    }
    fun reset() { prev = null }
}
