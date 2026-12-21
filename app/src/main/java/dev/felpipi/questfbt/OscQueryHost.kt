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
    private val name = "QuestyBody-${UUID.randomUUID().toString().take(6)}"
    private val server = ServerSocket(0)
    private val httpPort = server.localPort
    @Volatile private var alive = true
    private val pending = java.util.concurrent.Semaphore(0)   // conta os cancelamentos de anúncio concluídos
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

        httpThread = Thread { serveHttp() }.also { it.name = "QuestyBody-OSCQuery-HTTP"; it.isDaemon = true; it.start() }
        advertise("_oscjson._tcp.", httpPort)
        advertise("_osc._udp.", oscPort)
        Shared.status = "Anunciando QuestyBody ao VRChat…"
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
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { pending.release() }
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Shared.status = "OSCQuery ativo • UDP $oscPort • aguardando VRChat"
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) { pending.release() }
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

    // ---- OSCQuery address tree (spec: containers have no TYPE; leaves have TYPE + ACCESS) ----
    private class Node(val path: String, val type: String?, val access: Int) {
        val kids = LinkedHashMap<String, Node>()
    }

    private val root = Node("/", null, 0).also { r ->
        fun leaf(path: String, type: String, access: Int = 2) {
            var cur = r
            var p = ""
            val parts = path.split('/').filter { it.isNotEmpty() }
            parts.forEachIndexed { i, part ->
                p += "/$part"
                cur = cur.kids.getOrPut(part) { if (i == parts.lastIndex) Node(p, type, access) else Node(p, null, 0) }
            }
        }
        // Same layout as VRChat's own reference tools: only the documented /pose leaves.
        leaf("/tracking/vrsystem/head/pose", "ffffff")
        leaf("/tracking/vrsystem/leftwrist/pose", "ffffff")
        leaf("/tracking/vrsystem/rightwrist/pose", "ffffff")
        leaf("/avatar/change", "s")
        leaf("/avatar/parameters", "b")
    }

    private fun toJson(n: Node): String {
        val sb = StringBuilder("{\"FULL_PATH\":\"${n.path}\",\"ACCESS\":${n.access}")
        if (n.type != null) sb.append(",\"TYPE\":\"${n.type}\"")
        if (n.kids.isNotEmpty()) {
            sb.append(",\"CONTENTS\":{")
            sb.append(n.kids.entries.joinToString(",") { "\"${it.key}\":${toJson(it.value)}" })
            sb.append("}")
        }
        return sb.append("}").toString()
    }

    private fun find(path: String): Node? {
        var cur = root
        for (part in path.split('/').filter { it.isNotEmpty() }) cur = cur.kids[part] ?: return null
        return cur
    }

    private fun handle(client: Socket) {
        client.use { s ->
            try {
                s.soTimeout = 2000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val request = reader.readLine() ?: return
                while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
                val target = request.split(' ').getOrNull(1) ?: "/"
                val path = target.substringBefore('?')
                val query = target.substringAfter('?', "")
                Shared.oscQuerySeen = true
                Shared.status = "VRChat consultou o QuestyBody • aguardando poses"
                Shared.lastHttp = "${s.inetAddress?.hostAddress ?: "?"} → $target"

                var code = "200 OK"
                val body: String = when {
                    query.contains("HOST_INFO") -> hostInfo(s.localAddress)
                    else -> {
                        val node = find(path)
                        when {
                            node == null -> { code = "404 Not Found"; "{\"ERROR\":\"Not Found\"}" }
                            query == "TYPE" -> if (node.type != null) "{\"TYPE\":\"${node.type}\"}" else "{}"
                            query == "ACCESS" -> "{\"ACCESS\":${node.access}}"
                            query == "FULL_PATH" -> "{\"FULL_PATH\":\"${node.path}\"}"
                            query == "VALUE" -> { code = "204 No Content"; "" }
                            else -> toJson(node)
                        }
                    }
                }
                val payload = body.toByteArray(Charsets.UTF_8)
                val out = s.getOutputStream()
                out.write(("HTTP/1.1 $code\r\nContent-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: ${payload.size}\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n").toByteArray(Charsets.US_ASCII))
                out.write(payload); out.flush()
            } catch (_: Exception) { }
        }
    }

    // EXTENSIONS must be an OBJECT of booleans per the OSCQuery spec (an array breaks VRChat's parser).
    private fun hostInfo(connectedVia: java.net.InetAddress?): String {
        val ip = (connectedVia as? Inet4Address)?.takeIf { !it.isAnyLocalAddress }?.hostAddress ?: localIpv4()
        return "{\"NAME\":\"$name\",\"EXTENSIONS\":{\"ACCESS\":true,\"VALUE\":false,\"TYPE\":true,\"DESCRIPTION\":false}," +
            "\"OSC_IP\":\"$ip\",\"OSC_PORT\":$oscPort,\"OSC_TRANSPORT\":\"UDP\"}"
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

    fun close() {
        alive = false
        try { server.close() } catch (_: Exception) { }
        val n = registrations.size
        registrations.forEach { try { nsd.unregisterService(it) } catch (_: Exception) { pending.release() } }
        registrations.clear()
        // espera o 'tchau' do mDNS sair antes de devolver: senão um Iniciar logo em seguida disputa com o anúncio antigo
        try { pending.tryAcquire(n, 1500, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { }
        try { multicastLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) { }
    }
}
