package dev.felpipi.questfbt

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** OSCQuery HTTP endpoint + Android NSD (mDNS/DNS-SD) advertisements. */
class OscQueryHost(private val context: Context, private val oscPort: Int) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val registrations = CopyOnWriteArrayList<NsdManager.RegistrationListener>()
    private val name = "QuestBody-${UUID.randomUUID().toString().take(6)}"
    private val server = ServerSocket(0)
    private val httpPort = server.localPort
    @Volatile private var alive = true
    private var httpThread: Thread? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start() {
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("questbody:mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) { }

        httpThread = Thread { serveHttp() }.also { it.name = "QuestBody-OSCQuery-HTTP"; it.isDaemon = true; it.start() }
        advertise("_oscjson._tcp.", httpPort)
        advertise("_osc._udp.", oscPort)
        Shared.status = "Anunciando QuestBody ao VRChat…"
    }

    private fun advertise(type: String, port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = type
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Shared.status = "Falha no anúncio $type (código $errorCode)"
            }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { }
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Shared.status = "OSCQuery ativo • UDP $oscPort • aguardando VRChat"
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) { }
        }
        registrations.add(listener)
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (e: Exception) { Shared.status = "Erro mDNS: ${e.message}" }
    }

    private fun serveHttp() {
        while (alive) {
            try {
                val client = server.accept()
                Thread { handle(client) }.also { it.isDaemon = true; it.start() }
            } catch (_: Exception) { if (alive) Shared.status = "Erro no servidor OSCQuery" }
        }
    }

    private fun handle(client: Socket) {
        client.use { s ->
            try {
                s.soTimeout = 2000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val request = reader.readLine() ?: return
                while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
                val target = request.split(' ').getOrNull(1) ?: "/"
                val body = when {
                    target.contains("HOST_INFO") -> { Shared.oscQuerySeen = true; Shared.status = "VRChat consultou o QuestBody • aguardando poses"; hostInfo() }
                    target.substringBefore('?') == "/" -> { Shared.oscQuerySeen = true; Shared.status = "VRChat consultou o QuestBody • aguardando poses"; rootTree() }
                    target.substringBefore('?') == "/tracking" -> trackingTree("/tracking")
                    target.substringBefore('?') == "/tracking/vrsystem" -> trackingTree("/tracking/vrsystem")
                    target.substringBefore('?').startsWith("/tracking/vrsystem/") -> endpoint(target.substringBefore('?'))
                    else -> null
                }
                val status = if (body == null) "404 Not Found" else "200 OK"
                val payload = (body ?: "{\"ERROR\":\"Not Found\"}").toByteArray(Charsets.UTF_8)
                val out = s.getOutputStream()
                out.write(("HTTP/1.1 $status\r\nContent-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: ${payload.size}\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n").toByteArray(Charsets.US_ASCII))
                out.write(payload); out.flush()
            } catch (_: Exception) { }
        }
    }

    private fun hostInfo(): String {
        val ip = localIpv4()
        return "{\"NAME\":\"$name\",\"OSC_IP\":\"$ip\",\"OSC_PORT\":$oscPort,\"OSC_TRANSPORT\":\"UDP\",\"EXTENSIONS\":[\"ACCESS\",\"TYPE\",\"VALUE\"]}"
    }

    private fun localIpv4(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback || intf.isVirtual) continue
                val addresses = intf.inetAddresses
                while (addresses.hasMoreElements()) {
                    val a = addresses.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) return a.hostAddress ?: "127.0.0.1"
                }
            }
        } catch (_: Exception) { }
        return "127.0.0.1"
    }

    private fun rootTree() = "{\"FULL_PATH\":\"/\",\"CONTENTS\":{\"tracking\":${trackingTree("/tracking")}}}"

    private fun trackingTree(path: String): String {
        if (path == "/tracking") return "{\"FULL_PATH\":\"/tracking\",\"CONTENTS\":{\"vrsystem\":${trackingTree("/tracking/vrsystem")}}}"
        val head = trackingNode("head")
        val left = trackingNode("leftwrist")
        val right = trackingNode("rightwrist")
        val genericPose = poseNode("/tracking/vrsystem/pose")
        return "{\"FULL_PATH\":\"/tracking/vrsystem\",\"CONTENTS\":{" +
            "\"head\":$head," +
            "\"leftwrist\":$left," +
            "\"rightwrist\":$right," +
            "\"pose\":$genericPose}}"
    }

    // Expose both the documented leaf (/head/pose) and the short OSC address
    // (/head) used by some VRChat builds, so either discovery convention matches.
    private fun trackingNode(part: String): String {
        val base = "/tracking/vrsystem/$part"
        return "{\"FULL_PATH\":\"$base\",\"ACCESS\":2,\"TYPE\":\"ffffff\",\"DESCRIPTION\":\"VRChat system pose\",\"CONTENTS\":{\"pose\":${poseNode("$base/pose")}}}"
    }

    private fun poseNode(path: String) = "{\"FULL_PATH\":\"$path\",\"ACCESS\":2,\"TYPE\":\"ffffff\",\"DESCRIPTION\":\"VRChat head/wrist pose\"}"

    private fun endpoint(path: String): String? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.size == 3 && parts[0] == "tracking" && parts[1] == "vrsystem" && parts[2] in listOf("head", "leftwrist", "rightwrist")) {
            return trackingNode(parts[2])
        }
        if (parts.size == 4 && parts[0] == "tracking" && parts[1] == "vrsystem" && parts[2] in listOf("head", "leftwrist", "rightwrist") && parts[3] == "pose") {
            return poseNode(path)
        }
        if (path == "/tracking/vrsystem/pose") return poseNode(path)
        return null
    }

    fun close() {
        alive = false
        try { server.close() } catch (_: Exception) { }
        registrations.forEach { try { nsd.unregisterService(it) } catch (_: Exception) { } }
        registrations.clear()
        try { multicastLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) { }
    }
}
