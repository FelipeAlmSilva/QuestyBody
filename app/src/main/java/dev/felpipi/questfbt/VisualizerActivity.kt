package dev.felpipi.questfbt

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView

/**
 * Skeleton viewer + simulator. "Simulador" feeds fake head/hand poses to a private estimator (it never touches
 * the live one), so poses can be tested without VRChat or even without a Quest. "Ao vivo" shows what the
 * service is sending to VRChat right now. Settings are shared, so the sliders in the main screen apply here too.
 */
class VisualizerActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var view: SkeletonView
    private lateinit var checksTv: TextView
    private lateinit var resultsTv: TextView
    private lateinit var modeBtn: Button
    private lateinit var scenarioSp: Spinner
    private val sim = Sim()
    private val liveMonitor = SanityMonitor()
    private var live = false
    private var lastNs = 0L
    private var lastLive: Frame? = null
    private var checks: List<Check> = emptyList()
    private var textTick = 0
    private var scenarioNames: List<String> = emptyList()
    private val poseNames = listOf("Automático", "Sentar (cadeira)", "Pernas cruzadas", "Ajoelhar", "Deitar de costas", "Deitar lado esquerdo", "Deitar lado direito")

    private fun tv(t: String, size: Float = 14f) = TextView(this).apply { text = t; textSize = size; setPadding(0, 8, 0, 8) }
    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (x in v) addView(x, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    private fun holdBtn(label: String, on: (Boolean) -> Unit) = Button(this).apply {
        text = label
        setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { if (sim.scenario != null) sim.stopScenario(); on(true) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> on(false)
                else -> {}
            }
            true
        }
    }
    private fun spinner(options: List<String>, onSel: (Int) -> Unit): Spinner {
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { onSel(pos) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        return sp
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val cfg = Shared.cfg
        view = SkeletonView(this)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 16, 32, 32) }

        col.addView(row(btn("Frente") { view.mode = 0 }, btn("Lado") { view.mode = 1 }, btn("De cima") { view.mode = 2 }))
        modeBtn = btn("Modo: Simulador (toque pra ver ao vivo)") {
            live = !live
            lastLive = null; liveMonitor.reset(); sim.monitor.reset()
            updateModeText()
        }
        col.addView(modeBtn)
        col.addView(tv("Verde = pra cima do quadril, azul = pra frente. Laranja quadril, azul pés, roxo peito, verde-água joelhos, cinza cotovelos, vermelho mãos.", 12f))

        col.addView(tv("Cenários de teste (simulador)", 16f))
        scenarioNames = Scenarios.build(cfg.height * 0.93f).map { it.name }
        scenarioSp = spinner(scenarioNames) { }
        col.addView(scenarioSp)
        col.addView(row(
            btn("Rodar") {
                live = false; updateModeText()
                val list = Scenarios.build(cfg.height * 0.93f)
                sim.start(list[scenarioSp.selectedItemPosition.coerceIn(0, list.size - 1)])
            },
            btn("Parar") { sim.stopScenario() },
            btn("Resetar") { sim.stopScenario(); sim.manual.x = 0f; sim.manual.z = 0f; sim.manual.yaw = 0f; sim.yaw = 0f; sim.est.resetRequested = true }
        ))

        col.addView(tv("Controle manual (simulador)", 16f))
        val hLabel = tv("Altura da cabeça: ${(sim.manual.headY * 100).toInt()} cm")
        col.addView(hLabel)
        col.addView(SeekBar(this).apply {
            max = 190
            progress = (sim.manual.headY * 100).toInt() - 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    if (!user) return
                    if (sim.scenario != null) sim.stopScenario()
                    sim.manual.headY = (10 + p) / 100f
                    hLabel.text = "Altura da cabeça: ${10 + p} cm"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        col.addView(row(
            holdBtn("▲ Andar") { sim.manual.walk = if (it) 1f else 0f },
            holdBtn("▼ Ré") { sim.manual.walk = if (it) -1f else 0f },
            holdBtn("◄ Girar") { sim.manual.turn = if (it) -1f else 0f },
            holdBtn("Girar ►") { sim.manual.turn = if (it) 1f else 0f }
        ))
        col.addView(row(
            holdBtn("← Lado") { sim.manual.strafe = if (it) -1f else 0f },
            holdBtn("Lado →") { sim.manual.strafe = if (it) 1f else 0f }
        ))
        col.addView(tv("Mãos"))
        col.addView(spinner(Hands.NAMES) { sim.manual.hands = Hands.ALL[it] })
        col.addView(tv("Pose"))
        col.addView(spinner(poseNames) { if (live) Shared.uiPose = it else sim.manual.pose = it })
        col.addView(tv("Movimentos"))
        col.addView(row(
            btn("Chute") { sim.est.triggerMove(0, 1) },
            btn("Chute alto") { sim.est.triggerMove(1, 1) },
            btn("Pulo") { sim.est.triggerMove(2, 1) },
            btn("Pisão") { sim.est.triggerMove(3, 1) }
        ))
        col.addView(btn("Tornozelos cruzados (3 s)") { sim.est.crossUntil = System.currentTimeMillis() + 3000 })

        col.addView(tv("Verificações automáticas", 16f))
        checksTv = tv("", 13f); col.addView(checksTv)
        col.addView(btn("Rodar todos os cenários de uma vez") { runAll() })
        resultsTv = tv("", 12f); col.addView(resultsTv)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.1f))
        root.addView(ScrollView(this).apply { addView(col) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        updateModeText()
        lastNs = System.nanoTime()
        tick()
    }

    private fun updateModeText() {
        modeBtn.text = if (live) "Modo: Ao vivo / VRChat (toque pra simular)" else "Modo: Simulador (toque pra ver ao vivo)"
    }

    private fun runAll() {
        resultsTv.text = "Rodando…"
        val h = Shared.cfg.height
        Thread {
            val sb = StringBuilder()
            var total = 0
            for (sc in Scenarios.build(h * 0.93f)) {
                val s = Sim()
                s.start(sc)
                val fails = LinkedHashMap<String, Int>()
                while (s.t < sc.duration + 0.5f) {
                    s.step(1f / 50f)
                    for (c in s.checks) if (!c.ok) fails[c.name] = (fails[c.name] ?: 0) + 1
                }
                if (fails.isEmpty()) sb.append("✓ ").append(sc.name).append('\n')
                else {
                    sb.append("✗ ").append(sc.name).append('\n')
                    for ((k, v) in fails) { sb.append("    ").append(k).append(": ").append(v).append(" frames\n"); total += v }
                }
            }
            sb.append(if (total == 0) "\nTudo certo." else "\n$total verificações falharam.")
            runOnUiThread { resultsTv.text = sb.toString() }
        }.start()
    }

    private fun tick() {
        val now = System.nanoTime()
        val dt = ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
        lastNs = now
        var cap = ""
        if (live) {
            val f = Shared.liveFrame
            if (f != null) {
                view.frame = f; view.head = Shared.liveHead; view.lh = Shared.liveLh; view.rh = Shared.liveRh
                val hd = Shared.liveHead
                if (f !== lastLive && hd != null) { lastLive = f; checks = liveMonitor.run(f, hd, Shared.liveLh, Shared.liveRh, Shared.cfg) }
                cap = "AO VIVO • pose: ${poseNames.getOrElse(f.pose) { "?" }}"
            } else cap = "AO VIVO • sem dados (inicie o serviço e abra o VRChat)"
        } else {
            val f = sim.step(dt)
            view.frame = f; view.head = sim.head; view.lh = sim.lh; view.rh = sim.rh
            checks = sim.checks
            val sc = sim.scenario
            cap = "SIMULADOR • pose: ${poseNames.getOrElse(f.pose) { "?" }}" + if (sc != null) " • ${sc.name} %.1fs".format(sim.t) else ""
        }
        view.caption = cap + " • " + listOf("frente", "lado", "de cima")[view.mode]
        view.invalidate()

        if (++textTick >= 8) {
            textTick = 0
            val bad = checks.filter { !it.ok }
            checksTv.text = if (checks.isEmpty()) "(sem dados)" else
                (if (bad.isEmpty()) "✓ ${checks.size} verificações OK" else bad.joinToString("\n") { "✗ ${it.name}: ${it.detail}" })
            checksTv.setTextColor(if (bad.isEmpty()) Color.rgb(46, 160, 67) else Color.rgb(220, 60, 60))
        }
        ui.postDelayed({ tick() }, 16)
    }

    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }
}
