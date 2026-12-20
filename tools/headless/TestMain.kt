import dev.felpipi.questfbt.*
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * Roda todos os cenários do simulador contra o estimador, sem Android e sem VRChat.
 * Uso: java [-Ddump=1] -jar test.jar <hz> [filtro]   (sai com código 1 se alguma verificação falhar)
 * Com -Ddump=1 grava os quadros em arquivos json na pasta out, que o render.py desenha.
 */
fun main(args: Array<String>) {
    val hz = if (args.isNotEmpty()) args[0].toFloat() else 50f
    val dt = 1f / hz
    val only = if (args.size > 1) args[1] else null
    val dump = System.getProperty("dump") != null
    if (dump) File("out").mkdirs()
    val eye = Shared.cfg.height * 0.93f
    val names = Scenarios.build(eye).map { it.name }
    var totalFail = 0
    for (name in names) {
        if (only != null && !name.contains(only)) continue
        Shared.uiPose = 0; Shared.avatarPose = 0
        val sc = Scenarios.build(eye).first { it.name == name }
        val sim = Sim(BodyEstimator())
        sim.start(sc)
        val fails = LinkedHashMap<String, MutableList<String>>()
        val json = StringBuilder("[")
        var n = 0; var nextDump = 0f
        var stepsL = 0; var stepsR = 0; var prevL = false; var prevR = false
        val posesSeen = LinkedHashSet<Int>()
        while (sim.t < sc.duration + 0.5f) {
            val f = sim.step(dt)
            posesSeen.add(f.pose)
            for (c in sim.checks) if (!c.ok) fails.getOrPut(c.name) { ArrayList() }.add("t=%.2f %s".format(sim.t, c.detail))
            if (f.pose == 0) {
                val l = f.pos[1].y > 0.02f; val r = f.pos[2].y > 0.02f
                if (l && !prevL) stepsL++
                if (r && !prevR) stepsR++
                prevL = l; prevR = r
            }
            if (dump && sim.t >= nextDump) {
                nextDump += 0.25f
                fun v(a: V3?) = if (a == null) "null" else "[%.3f,%.3f,%.3f]".format(a.x, a.y, a.z)
                if (n++ > 0) json.append(",")
                json.append("{\"t\":%.2f,\"pose\":%d,\"head\":%s,\"lh\":%s,\"rh\":%s,\"pos\":[%s],\"rot\":[%s]}".format(
                    sim.t, f.pose, v(sim.head), v(sim.lh), v(sim.rh), f.pos.joinToString(",") { v(it) }, f.rot.joinToString(",") { v(it) }))
            }
        }
        if (dump) File("out/" + name.replace(Regex("[^A-Za-z0-9]+"), "_") + ".json").writeText(json.append("]").toString())
        println("${if (fails.isEmpty()) "OK   " else "FALHA"} $name | poses=$posesSeen passos E/D=$stepsL/$stepsR")
        for ((k, v) in fails) { totalFail += v.size; println("     - $k: ${v.size} frames (ex.: ${v.first()})") }
    }

    // Estresse: movimento aleatório por 90 s. Só os erros graves contam (NaN, perna impossível, teletransporte).
    if (only == null) {
        val rnd = Random(42)
        Shared.uiPose = 0
        val sim = Sim(BodyEstimator())
        val m = sim.manual
        var hTarget = eye; var heading = 0f; var speed = 0f; var next = 0f
        val serious = setOf("Valores válidos (sem NaN)", "Pernas alcançáveis", "Pés não atravessam o chão", "Sem teletransporte entre frames")
        val fails = LinkedHashMap<String, Int>()
        var t = 0f
        while (t < 90f) {
            if (t >= next) {
                next = t + 0.5f + rnd.nextFloat() * 3f
                hTarget = if (rnd.nextFloat() < 0.5f) eye else 0.1f * eye + rnd.nextFloat() * 0.9f * eye
                speed = if (rnd.nextFloat() < 0.4f) 0f else rnd.nextFloat() * 1.6f
                heading = rnd.nextFloat() * 360f
                m.hands = Hands.ALL[rnd.nextInt(Hands.ALL.size)]
                if (System.getProperty("nomoves") == null && rnd.nextFloat() < 0.1f) sim.est.triggerMove(rnd.nextInt(4), rnd.nextInt(2))
            }
            m.headY += (hTarget - m.headY).coerceIn(-1.5f * dt, 1.5f * dt)
            val hr = (heading * PI.toFloat() / 180f)
            m.x += sin(hr) * speed * dt; m.z += kotlin.math.cos(hr) * speed * dt
            m.yaw += ((heading - m.yaw + 540f) % 360f - 180f).coerceIn(-180f * dt, 180f * dt)
            sim.step(dt)
            for (c in sim.checks) if (!c.ok && c.name in serious) {
                fails[c.name] = (fails[c.name] ?: 0) + 1
                if (System.getProperty("verbose") != null) println("   t=%.2f pose=%d head=(%.2f,%.2f,%.2f) %s: %s".format(t, sim.frame!!.pose, sim.head.x, sim.head.y, sim.head.z, c.name, c.detail))
            }
            t += dt
        }
        println("${if (fails.isEmpty()) "OK   " else "FALHA"} Estresse aleatório (90 s)")
        for ((k, v) in fails) { totalFail += v; println("     - $k: $v frames") }
    }
    println("TOTAL de verificações falhas: $totalFail")
    if (totalFail > 0) exitProcess(1)
}
