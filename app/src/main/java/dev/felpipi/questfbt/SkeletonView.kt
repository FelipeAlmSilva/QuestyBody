package dev.felpipi.questfbt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Draws the estimated body (front, side or top view), centered on the head. Same logic as the headless renderer. */
class SkeletonView(ctx: Context) : View(ctx) {
    var frame: Frame? = null
    var head: V3? = null
    var lh: V3? = null
    var rh: V3? = null
    var mode = 1            // 0 frente, 1 lado, 2 de cima
    var caption = ""
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun sx(v: V3, hd: V3, k: Float) = width / 2f + (if (mode == 1) v.z - hd.z else v.x - hd.x) * k
    private fun sy(v: V3, hd: V3, k: Float) = if (mode == 2) height / 2f - (v.z - hd.z) * k else height * 0.93f - v.y * k

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF14111F.toInt())
        val f = frame
        val hd = head
        p.textSize = 30f; p.style = Paint.Style.FILL; p.color = 0xFFCCCCCC.toInt()
        if (f == null || hd == null) { c.drawText("Sem dados ainda", 24f, 48f, p); return }
        val k = if (mode == 2) minOf(width, height) / 2.4f else height / 2.1f

        // chão, grade e régua
        p.color = 0xFF3A3560.toInt(); p.strokeWidth = 2f
        if (mode != 2) {
            c.drawLine(0f, height * 0.93f, width.toFloat(), height * 0.93f, p)
            for (m in 1..2) {
                val y = height * 0.93f - m * k
                c.drawLine(0f, y, 24f, y, p)
                c.drawText("$m m", 30f, y + 10f, p)
            }
        } else {
            c.drawLine(0f, height / 2f, width.toFloat(), height / 2f, p)
            c.drawLine(width / 2f, 0f, width / 2f, height.toFloat(), p)
        }

        fun ln(a: V3, b: V3, col: Int, w: Float) {
            p.style = Paint.Style.FILL; p.color = col; p.strokeWidth = w
            c.drawLine(sx(a, hd, k), sy(a, hd, k), sx(b, hd, k), sy(b, hd, k), p)
        }
        fun dot(a: V3, col: Int, r: Float) {
            p.style = Paint.Style.FILL; p.color = col
            c.drawCircle(sx(a, hd, k), sy(a, hd, k), r, p)
        }

        val pos = f.pos
        // ossos: cabeça-peito-quadril, pernas, braços
        ln(hd, pos[3], 0xFF9990C0.toInt(), 6f)
        ln(pos[3], pos[0], 0xFFFFFFFF.toInt(), 6f)
        for (i in 0..1) { ln(pos[0], pos[4 + i], 0xFFFFFFFF.toInt(), 6f); ln(pos[4 + i], pos[1 + i], 0xFFFFFFFF.toInt(), 6f) }
        val hands = arrayOf(lh, rh)
        for (i in 0..1) {
            val h = hands[i]
            if (h != null) { ln(pos[3], pos[6 + i], 0x66AAAAAA, 3f); ln(pos[6 + i], h, 0x66AAAAAA, 3f) }
        }

        // eixos do quadril: verde = pra cima do corpo, azul = pra frente do corpo
        val ax = Rig.axes(f.rot[0])
        ln(pos[0], pos[0] + ax.up * 0.3f, 0xFF2ECC71.toInt(), 5f)
        ln(pos[0], pos[0] + ax.fwd * 0.3f, 0xFF3498DB.toInt(), 5f)

        // juntas
        val cols = intArrayOf(0xFFE67E22.toInt(), 0xFF2980B9.toInt(), 0xFF2980B9.toInt(), 0xFF9B59B6.toInt(),
            0xFF1ABC9C.toInt(), 0xFF1ABC9C.toInt(), 0xFF95A5A6.toInt(), 0xFF95A5A6.toInt())
        for (i in 0 until 8) dot(pos[i], cols[i], 10f)
        for (h in hands) if (h != null) dot(h, 0xFFE74C3C.toInt(), 9f)
        p.style = Paint.Style.STROKE; p.color = 0xFFFFFFFF.toInt(); p.strokeWidth = 4f
        c.drawCircle(sx(hd, hd, k), sy(hd, hd, k), 26f, p)

        p.style = Paint.Style.FILL; p.color = 0xFFCCCCCC.toInt(); p.textSize = 28f
        c.drawText(caption, 24f, 40f, p)
    }
}
