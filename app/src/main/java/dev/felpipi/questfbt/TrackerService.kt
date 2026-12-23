package dev.felpipi.questfbt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.math.abs

class TrackerService : Service() {
    @Volatile private var alive = false
    @Volatile private var runId = 0
    private var thread: Thread? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (alive) return START_STICKY
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("fbt", "QuestyBody", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "fbt")
            .setContentTitle("QuestyBody rodando")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        startForeground(1, n)
        if (wake == null || wake?.isHeld == false) {
            wake = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "questfbt:osc").apply { acquire() }
        }
        val prevThread = thread
        runId++
        val myRun = runId
        alive = true
        Shared.running = true
        thread = Thread {
            try { prevThread?.join(2500) } catch (_: InterruptedException) { }
            if (alive && myRun == runId) loop(myRun)
        }.also { it.name = "QuestyBody-Loop"; it.isDaemon = true; it.start() }
        return START_STICKY
    }

    private fun onAvatar(id: String) {
        val prefs = getSharedPreferences("fbt", MODE_PRIVATE)
        Shared.avatarId = id
        if (!Shared.autoProfile) return
        val p = prefs.getString("p:$id", null)
        if (p != null) { Shared.cfg.fromJson(p); Shared.activeProfile = id }
        else { Shared.cfg.fromJson(prefs.getString("default", "{}") ?: "{}"); Shared.activeProfile = null }
        Shared.cfgVersion++
    }

    private fun loop(myRun: Int) {
        var head: V3? = null
        var safeHeadYaw = 0f
        var lh: V3? = null
        var rh: V3? = null
        var gotHead = false
        var lastLeftHandNs = 0L
        var lastRightHandNs = 0L
        var gl = 0; var gr = 0; var pgl = 0; var pgr = 0
        var lastSend = System.nanoTime()
        var lastParams = 0L
        var count = 0
        var countStart = System.currentTimeMillis()
        var oscHost: OscQueryHost? = null
        var rxSocket: DatagramSocket? = null
        var txSocket: DatagramSocket? = null
        val est = Shared.estimator
        val cfg = Shared.cfg

        try {
            val rx = DatagramSocket(null)
            rxSocket = rx
            rx.reuseAddress = true
            rx.bind(InetSocketAddress(0))
            rx.soTimeout = 16
            val tx = DatagramSocket()
            txSocket = tx
            Shared.oscQuerySeen = false
            Shared.udpPackets = 0; Shared.lastUdpAddr = "-"; Shared.lastHttp = "-"
            oscHost = OscQueryHost(this, rx.localPort).also { it.start() }
            var hostStartMs = System.currentTimeMillis()
            var pktsAtStart = Shared.udpPackets
            var rebuilds = 0

            fun rebuildHost(reason: String) {
                Shared.status = reason
                try { oscHost?.close() } catch (_: Exception) { }
                oscHost = OscQueryHost(this@TrackerService, rx.localPort).also { it.start() }
                hostStartMs = System.currentTimeMillis(); pktsAtStart = Shared.udpPackets
            }

            val target = InetAddress.getByName("127.0.0.1")
            val buf = ByteArray(4096)
            val pkt = DatagramPacket(buf, buf.size)
            Shared.status = "Anunciando QuestyBody ao VRChat…"

            while (alive && myRun == runId) {
                // Drena todos os pacotes disponíveis na fila para evitar atraso acumulado
                var drained = 0
                while (drained < 20) {
                    try {
                        pkt.length = buf.size
                        rx.receive(pkt)
                        rx.soTimeout = 1
                        drained++
                        Shared.udpPackets++
                        Osc.parse(buf, pkt.length) { addr, v ->
                            Shared.lastUdpAddr = addr
                            if (addr.startsWith("/tracking/vrsystem/")) {
                                val f = v.filterIsInstance<Float>()
                                if (f.size >= 6) when (addr) {
                                    "/tracking/vrsystem/head", "/tracking/vrsystem/head/pose" -> {
                                        head = V3(f[0], f[1], f[2])
                                        // Evita Gimbal Lock quando olha totalmente para cima ou para baixo
                                        if (abs(f[3]) < 75f) safeHeadYaw = f[4]
                                        gotHead = true
                                    }
                                    "/tracking/vrsystem/leftwrist", "/tracking/vrsystem/leftwrist/pose", "/tracking/vrsystem/leftcontroller/pose" -> {
                                        lh = V3(f[0], f[1], f[2]); lastLeftHandNs = System.nanoTime()
                                    }
                                    "/tracking/vrsystem/rightwrist", "/tracking/vrsystem/rightwrist/pose", "/tracking/vrsystem/rightcontroller/pose" -> {
                                        rh = V3(f[0], f[1], f[2]); lastRightHandNs = System.nanoTime()
                                    }
                                }
                            } else when (addr) {
                                "/avatar/change" -> (v.firstOrNull() as? String)?.let { onAvatar(it) }
                                "/avatar/parameters/GestureLeft" -> gl = (v.firstOrNull() as? Float)?.toInt() ?: 0
                                "/avatar/parameters/GestureRight" -> gr = (v.firstOrNull() as? Float)?.toInt() ?: 0
                                "/avatar/parameters/QuestPose" -> Shared.avatarPose = (v.firstOrNull() as? Float)?.toInt() ?: 0
                            }
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        break
                    }
                }
                rx.soTimeout = 16

                val now = System.currentTimeMillis()
                for (m in 0 until 5) {
                    val g = cfg.moveGesture[m]
                    if (g == 0) continue
                    val h = cfg.moveHand[m]
                    val cur = if (h == 0) gl else gr
                    val prev = if (h == 0) pgl else pgr
                    if (m == 4) { if (cur == g) est.crossUntil = now + 200 }
                    else if (cur == g && prev != g) est.triggerMove(m, h)
                }
                pgl = gl; pgr = gr

                val h = head
                if (gotHead && h != null) {
                    gotHead = false
                    val t = System.nanoTime()
                    val dt = (t - lastSend) / 1e9f
                    lastSend = t
                    Shared.headY = h.y
                    // Não reutiliza indefinidamente a última posição de uma mão perdida.
                    // Isso evita que um controle desconectado congele a direção estimada do tronco.
                    val handNow = System.nanoTime()
                    val freshLh = lh.takeIf { handNow - lastLeftHandNs <= 500_000_000L }
                    val freshRh = rh.takeIf { handNow - lastRightHandNs <= 500_000_000L }
                    val f = est.update(h, safeHeadYaw, freshLh, freshRh, dt)
                    Shared.liveFrame = f; Shared.liveHead = h; Shared.liveLh = freshLh; Shared.liveRh = freshRh

                    val msgs = ArrayList<ByteArray>(16)
                    for (i in 0 until 8) {
                        if (i in 4..5 && !cfg.knees) continue
                        if (i == 3 && !cfg.chest) continue
                        if (i in 6..7 && !cfg.elbows) continue
                        val n = i + 1
                        msgs.add(Osc.message("/tracking/trackers/$n/position", f.pos[i].x, f.pos[i].y, f.pos[i].z))
                        msgs.add(Osc.message("/tracking/trackers/$n/rotation", f.rot[i].x, f.rot[i].y, f.rot[i].z))
                    }
                    if (cfg.sendParams && now - lastParams >= 100) {
                        lastParams = now
                        msgs.add(Osc.message("/avatar/parameters/QFBT_Crouching", f.crouch))
                        msgs.add(Osc.message("/avatar/parameters/QFBT_Moving", f.speed > 0.15f))
                        msgs.add(Osc.message("/avatar/parameters/QFBT_Speed", f.speed))
                        msgs.add(Osc.message("/avatar/parameters/QFBT_Lean", f.lean))
                        msgs.add(Osc.message("/avatar/parameters/QFBT_Pose", f.pose))
                        msgs.add(Osc.message("/avatar/parameters/QFBT_Dancing", f.dancing))
                    }
                    val data = Osc.bundle(msgs)
                    tx.send(DatagramPacket(data, data.size, target, 9000))
                    count++
                    Shared.status = "Tracking ativo • enviando trackers"
                }

                if (Shared.reannounce) {
                    Shared.reannounce = false; rebuilds = 0; rebuildHost("Reanunciando QuestyBody ao VRChat…")
                } else if (Shared.udpPackets == pktsAtStart && now - hostStartMs > 7000 && rebuilds < 4) {
                    rebuilds++
                    rebuildHost("Sem resposta do VRChat • reanunciando ($rebuilds/4)…")
                }

                if (now - countStart >= 1000) {
                    Shared.rxPerSec = count; count = 0; countStart = now
                    if (Shared.rxPerSec == 0 && alive) {
                        Shared.status = if (Shared.oscQuerySeen) "VRChat encontrou QuestyBody • aguardando poses" else "Anunciando QuestyBody • aguardando VRChat"
                    }
                }
            }
        } catch (e: Exception) {
            if (alive && myRun == runId) Shared.status = "Erro: ${e.message}"
        } finally {
            try { rxSocket?.close() } catch (_: Exception) { }
            try { txSocket?.close() } catch (_: Exception) { }
            try { oscHost?.close() } catch (_: Exception) { }
            // Se o loop falhar sozinho, encerra o serviço para permitir uma nova partida limpa.
            if (myRun == runId) {
                alive = false
                Shared.running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        alive = false
        runId++
        wake?.let { if (it.isHeld) it.release() }
        Shared.running = false
        Shared.status = "Parado"
        super.onDestroy()
    }
}
