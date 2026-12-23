import dev.felpipi.questfbt.*
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.system.exitProcess



private fun verifyAxisLock() {
    val lock = AxisLock()
    fun frame(v: V3) = Array(8) { v }
    val upright = lock.apply(frame(V3(18f, 35f, 24f)), 0, 1f / 50f)
    check(upright[0].z == 0f && upright[3].z == 0f) { "AxisLock: roll do tronco deveria ficar travado" }
    check(upright[4].x == 0f && upright[4].z == 0f) { "AxisLock: joelho deve manter apenas yaw" }
    val crossLegged = lock.apply(frame(V3(0f, 35f, 24f)), 2, 1f / 50f)
    check(kotlin.math.abs(crossLegged[1].z) > 0.01f) { "AxisLock: roll dos pés cruzados deve ser preservado" }
    val lying = lock.apply(frame(V3(-90f, 120f, 90f)), 4, 1f / 50f)
    check(lying.all { kotlin.math.abs(it.z) > 0.01f }) { "AxisLock: rotação completa deve ser preservada deitado" }

    val wrap = AxisLock()
    wrap.apply(frame(V3(0f, 179f, 0f)), 0, 1f / 50f)
    val across = wrap.apply(frame(V3(0f, -179f, 0f)), 0, 1f / 50f)
    check(kotlin.math.abs(angDiff(across[0].y, 179f)) <= 2.1f) { "AxisLock: yaw cruzando +/-180 deve seguir o caminho curto" }
}

private fun verifyOscProtocol() {
    val message = Osc.message("/questybody/test", 1.25f, 7, true, false, "ok")
    val seen = ArrayList<Pair<String, List<Any>>>()
    Osc.parse(message, message.size) { address, args -> seen += address to args }
    check(seen.size == 1) { "OSC: mensagem válida não foi decodificada" }
    check(seen[0].first == "/questybody/test") { "OSC: endereço incorreto" }
    val args = seen[0].second
    check(args.size == 5 && args[0] == 1.25f && args[1] == 7f && args[2] == 1f && args[3] == 0f && args[4] == "ok") {
        "OSC: argumentos decodificados incorretamente: $args"
    }

    val bundle = Osc.bundle(listOf(message, Osc.message("/second", 2f)))
    val bundled = ArrayList<String>()
    Osc.parse(bundle, bundle.size) { address, _ -> bundled += address }
    check(bundled == listOf("/questybody/test", "/second")) { "OSC: bundle inválido: $bundled" }

    // Pacotes truncados/malformados devem ser ignorados sem exceção nem callback parcial.
    var malformedCallbacks = 0
    Osc.parse(message, message.size - 1) { _, _ -> malformedCallbacks++ }
    Osc.parse(byteArrayOf('#'.code.toByte(), 'b'.code.toByte(), 'u'.code.toByte(), 'n'.code.toByte()), 4) { _, _ -> malformedCallbacks++ }
    check(malformedCallbacks == 0) { "OSC: pacote truncado foi aceito" }
}

/**
 * Roda todos os cenários do simulador contra o estimador, sem Android e sem VRChat.
 * Uso: java [-Ddump=1] -jar test.jar <hz> [filtro]   (sai com código 1 se alguma verificação falhar)
 * Com -Ddump=1 grava os quadros em arquivos json na pasta out, que o render.py desenha.
 */
fun main(args: Array<String>) {
    verifyOscProtocol()
    verifyAxisLock()
    println("OK   Protocolo OSC (mensagem, bundle e pacotes truncados)")
    println("OK   Axis Lock (eixos, poses especiais e continuidade angular)")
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
        val json = StringBuilder("[")
        var n = 0; var nextDump = 0f
        val res = Runner.run(sc, dt) { sim, f ->
            if (dump && sim.t >= nextDump) {
                nextDump += 0.25f
                fun v(a: V3?) = if (a == null) "null" else "[%.3f,%.3f,%.3f]".format(a.x, a.y, a.z)
                if (n++ > 0) json.append(",")
                json.append("{\"t\":%.2f,\"pose\":%d,\"head\":%s,\"lh\":%s,\"rh\":%s,\"pos\":[%s],\"rot\":[%s]}".format(
                    sim.t, f.pose, v(sim.head), v(sim.lh), v(sim.rh), f.pos.joinToString(",") { v(it) }, f.rot.joinToString(",") { v(it) }))
            }
        }
        if (dump) File("out/" + name.replace(Regex("[^A-Za-z0-9]+"), "_") + ".json").writeText(json.append("]").toString())
        println("${if (res.ok) "OK   " else "FALHA"} $name | poses=${res.poses} passos=${res.steps}")
        for ((k, v) in res.fails) { totalFail += v.size; println("     - $k: ${v.size} frames (ex.: ${v.first()})") }
        for (note in res.notes) { totalFail += 1; println("     - $note") }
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
