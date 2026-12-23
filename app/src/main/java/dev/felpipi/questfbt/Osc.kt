package dev.felpipi.questfbt

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

object Osc {
    private fun pad(o: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        o.write(b)
        repeat(4 - (b.size % 4)) { o.write(0) }
    }

    /** Args may be Float, Int, Boolean or String. */
    fun message(address: String, vararg a: Any): ByteArray {
        val o = ByteArrayOutputStream()
        pad(o, address)
        val tags = StringBuilder(",")
        for (x in a) tags.append(when (x) { is Float -> 'f'; is Int -> 'i'; is Boolean -> if (x) 'T' else 'F'; else -> 's' })
        pad(o, tags.toString())
        for (x in a) when (x) {
            is Float -> o.write(ByteBuffer.allocate(4).putFloat(x).array())
            is Int -> o.write(ByteBuffer.allocate(4).putInt(x).array())
            is Boolean -> {}
            else -> pad(o, x.toString())
        }
        return o.toByteArray()
    }

    fun bundle(msgs: List<ByteArray>): ByteArray {
        val o = ByteArrayOutputStream()
        o.write("#bundle".toByteArray(Charsets.US_ASCII)); o.write(0)
        o.write(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 1))
        for (m in msgs) {
            o.write(ByteBuffer.allocate(4).putInt(m.size).array())
            o.write(m)
        }
        return o.toByteArray()
    }

    private fun int(b: ByteArray, p: Int) =
        ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
            ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

    private fun readStr(b: ByteArray, p: Int, end: Int): Pair<String, Int>? {
        var i = p
        while (i < end && b[i].toInt() != 0) i++
        if (i >= end) return null
        val next = p + ((i - p) / 4 + 1) * 4
        if (next > end) return null
        return Pair(String(b, p, i - p, Charsets.UTF_8), next)
    }

    /** Callback gets Float (ints are converted) and String args. */
    fun parse(buf: ByteArray, len: Int, cb: (String, List<Any>) -> Unit) {
        if (len in 1..buf.size) element(buf, 0, len, cb)
    }

    private fun element(buf: ByteArray, start: Int, end: Int, cb: (String, List<Any>) -> Unit) {
        if (start < 0 || end > buf.size || end - start < 4) return
        if (buf[start] == '#'.code.toByte()) {
            // Bundle OSC: cabeçalho de 8 bytes + timetag de 8 bytes.
            if (end - start < 16) return
            var p = start + 16
            while (p <= end - 4) {
                val size = int(buf, p)
                p += 4
                if (size <= 0 || size > end - p) break
                element(buf, p, p + size, cb)
                p += size
            }
            return
        }
        val (addr, p1) = readStr(buf, start, end) ?: return
        if (p1 >= end) return
        val (tags, p2) = readStr(buf, p1, end) ?: return
        if (!tags.startsWith(",")) return
        val vals = ArrayList<Any>()
        var q = p2
        for (t in tags.drop(1)) {
            when (t) {
                'f' -> { if (q + 4 > end) return; vals.add(Float.fromBits(int(buf, q))); q += 4 }
                'i' -> { if (q + 4 > end) return; vals.add(int(buf, q).toFloat()); q += 4 }
                's' -> { val r = readStr(buf, q, end) ?: return; vals.add(r.first); q = r.second }
                'T' -> vals.add(1f)
                'F' -> vals.add(0f)
                else -> break
            }
        }
        cb(addr, vals)
    }
}
