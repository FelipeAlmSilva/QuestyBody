package dev.felpipi.questfbt

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private lateinit var col: LinearLayout
    private lateinit var status: TextView
    private lateinit var avatarTv: TextView
    private lateinit var lockBtn: Button
    private lateinit var startBtn: Button
    private val syncers = ArrayList<() -> Unit>()
    private var syncing = false
    private var seenVersion = 0

    private fun tv(t: String, size: Float = 16f) = TextView(this).apply { text = t; textSize = size; setPadding(0, 12, 0, 12) }
    private fun header(t: String) = tv(t, 20f).apply { setPadding(0, 40, 0, 8) }
    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

    private fun persist() {
        val key = Shared.activeProfile?.let { "p:$it" } ?: "default"
        prefs.edit().putString(key, Shared.cfg.toJson()).apply()
    }

    private fun slider(name: String, lo: Float, hi: Float, get: () -> Float, set: (Float) -> Unit, fmt: (Float) -> String) {
        val lbl = tv("")
        val sb = SeekBar(this).apply { max = 100 }
        fun show() { lbl.text = "$name: ${fmt(get())}" }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                if (!user) return
                set(lo + (hi - lo) * p / 100f); show(); persist()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        syncers.add { sb.progress = ((get() - lo) / (hi - lo) * 100f).toInt().coerceIn(0, 100); show() }
        col.addView(lbl); col.addView(sb)
    }

    private fun toggle(name: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val sw = Switch(this).apply { text = name; setPadding(0, 16, 0, 16) }
        sw.setOnCheckedChangeListener { _, c -> if (!syncing) { set(c); persist() } }
        syncers.add { sw.isChecked = get() }
        col.addView(sw)
    }

    private fun spinner(options: List<String>, get: () -> Int, onSel: (Int) -> Unit): Spinner {
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { if (!syncing) onSel(pos) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        syncers.add { sp.setSelection(get()) }
        return sp
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("fbt", MODE_PRIVATE)
        Shared.autoProfile = prefs.getBoolean("auto", true)
        Shared.cfg.fromJson(prefs.getString("default", "{}") ?: "{}")
        val cfg = Shared.cfg

        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 48, 48, 48) }
        col.addView(tv("QuestyBody", 28f))
        status = tv("Parado"); col.addView(status)
        startBtn = btn("Iniciar") {
            if (Shared.running) stopService(Intent(this, TrackerService::class.java))
            else startForegroundService(Intent(this, TrackerService::class.java))
        }
        col.addView(startBtn)
        col.addView(btn("Visualizador / simulador do esqueleto") { startActivity(Intent(this, VisualizerActivity::class.java)) })
        col.addView(btn("Reanunciar ao VRChat (se ele não achar o app)") { Shared.reannounce = true })

        col.addView(header("Corpo"))
        slider("Altura", 1.40f, 2.20f, { cfg.height }, { cfg.height = it }) { "${(it * 100).toInt()} cm" }
        toggle("Enviar joelhos", { cfg.knees }, { cfg.knees = it })
        toggle("Enviar peito", { cfg.chest }, { cfg.chest = it })
        toggle("Enviar cotovelos", { cfg.elbows }, { cfg.elbows = it })
        col.addView(btn("Resetar pés") { Shared.estimator.resetRequested = true })
        col.addView(btn("Calibração rápida (em pé, olhando reto)") {
            val hy = Shared.headY
            if (hy > 1.0f) { cfg.height = (hy / 0.93f).coerceIn(1.40f, 2.20f); persist(); syncUi() }
            Shared.estimator.resetRequested = true
        })
        col.addView(tv("Mede a altura pela cabeça e reposiciona os pés. Depois calibre de novo no VRChat.", 13f))

        col.addView(header("Pose"))
        col.addView(spinner(
            listOf("Automático", "Sentar (cadeira)", "Pernas cruzadas", "Ajoelhar", "Deitar de costas", "Deitar lado esquerdo", "Deitar lado direito"),
            { Shared.uiPose }, { Shared.uiPose = it }))
        col.addView(tv("Deitar: a direção é a que você olhava ao escolher a pose. O avatar também pode mudar a pose pelo parâmetro Int QuestPose (0 a 6).", 13f))

        toggle("Suavizar troca de poses", { cfg.smoothPoses }, { cfg.smoothPoses = it })
        slider("Duração da suavização", 0.1f, 1.5f, { cfg.poseBlend }, { cfg.poseBlend = it }) { "%.1f s".format(it) }
        slider("Altura do quadril na pose", -0.15f, 0.15f, { cfg.poseHip }, { cfg.poseHip = it }) { "%+d cm".format((it * 100).toInt()) }
        slider("Alcance das pernas na pose", 0.6f, 1.4f, { cfg.poseLeg }, { cfg.poseLeg = it }) { "${(it * 100).toInt()}%" }
        slider("Abertura dos joelhos e pés na pose", 0.5f, 2.0f, { cfg.poseSpread }, { cfg.poseSpread = it }) { "${(it * 100).toInt()}%" }

        col.addView(header("Ajuste fino"))
        val pct = { v: Float -> "${(v * 100).toInt()}%" }
        slider("Comprimento do passo", 0.5f, 1.5f, { cfg.stepLen }, { cfg.stepLen = it }, pct)
        slider("Altura do pé no passo", 0.0f, 2.0f, { cfg.footLift }, { cfg.footLift = it }, pct)
        slider("Velocidade do passo", 0.5f, 2.0f, { cfg.stepSpeed }, { cfg.stepSpeed = it }, pct)
        slider("Largura da postura", 0.3f, 2.0f, { cfg.stance }, { cfg.stance = it }, pct)
        slider("Inclinação do corpo", 0.0f, 2.0f, { cfg.lean }, { cfg.lean = it }, pct)
        slider("Reação do peito às mãos", 0.0f, 2.0f, { cfg.chestReact }, { cfg.chestReact = it }, pct)

        col.addView(header("Lock body"))
        lockBtn = btn("Travar corpo") {
            Shared.estimator.lockRequest = if (Shared.estimator.locked) 2 else 1
        }
        col.addView(lockBtn)
        slider("Destrava se a cabeça andar", 0.3f, 3.0f, { cfg.lockDist }, { cfg.lockDist = it }) { "%.1f m".format(it) }

        col.addView(header("Dança"))
        toggle("Modo dança (quadril e pés seguem o balanço)", { cfg.dance }, { cfg.dance = it })

        col.addView(header("Gestos que disparam movimentos"))
        val gestures = listOf("Off", "Fist", "HandOpen", "Fingerpoint", "Victory", "RockNRoll", "HandGun", "ThumbsUp")
        val names = listOf("Chute", "Chute alto", "Pulo girando", "Pisão", "Tornozelos cruzados (segura)")
        for (m in 0 until 5) {
            col.addView(tv(names[m], 15f))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(spinner(gestures, { cfg.moveGesture[m] }, { cfg.moveGesture[m] = it; persist() }))
            row.addView(spinner(listOf("Mão esq.", "Mão dir."), { cfg.moveHand[m] }, { cfg.moveHand[m] = it; persist() }))
            row.addView(btn("Play") {
                if (m == 4) Shared.estimator.crossUntil = System.currentTimeMillis() + 3000
                else Shared.estimator.triggerMove(m, cfg.moveHand[m])
            })
            col.addView(row)
        }

        col.addView(header("Parâmetros do avatar"))
        toggle("Enviar QFBT_Crouching, Moving, Speed, Lean, Pose, Dancing", { cfg.sendParams }, { cfg.sendParams = it })

        col.addView(header("Perfis por avatar"))
        avatarTv = tv("Avatar: (ainda não recebido)", 13f); col.addView(avatarTv)
        val auto = Switch(this).apply { text = "Trocar perfil sozinho ao mudar de avatar"; isChecked = Shared.autoProfile }
        auto.setOnCheckedChangeListener { _, c -> Shared.autoProfile = c; prefs.edit().putBoolean("auto", c).apply() }
        col.addView(auto)
        col.addView(btn("Salvar perfil deste avatar") {
            val id = Shared.avatarId
            if (id.isNotEmpty()) { Shared.activeProfile = id; persist() }
        })
        col.addView(btn("Apagar perfil deste avatar") {
            val id = Shared.avatarId
            if (id.isNotEmpty()) { prefs.edit().remove("p:$id").apply(); Shared.activeProfile = null }
        })

        col.addView(header("Como usar"))
        col.addView(tv(
            "1. VRChat: Action Menu > Options > OSC > Enabled.\n" +
            "2. Toque em Iniciar e aguarde o VRChat reconhecer o QuestyBody.\n" +
            "3. Aceite o aviso do VRChat para compartilhar dados de cabeça e pulsos.\n" +
            "4. Quando aparecer Tracking ativo, use Quick Menu > Calibrate FBT (T pose, dois gatilhos).\n" +
            "5. Mudou altura ou ligou/desligou joelho, peito ou cotovelo? Calibre de novo.\n" +
            "Gestos e perfis dependem do VRChat mandar os parâmetros do avatar por OSC.", 14f))

        setContentView(ScrollView(this).apply {
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        syncUi()
        tick()
    }

    private fun syncUi() { syncing = true; syncers.forEach { it() }; syncing = false }

    private fun tick() {
        if (Shared.cfgVersion != seenVersion) { seenVersion = Shared.cfgVersion; syncUi() }
        status.text = "${Shared.status}\nPoses/s: ${Shared.rxPerSec}   Cabeça: ${"%.2f".format(Shared.headY)} m" +
            "\nOSC recebido: ${Shared.udpPackets} pacotes • último: ${Shared.lastUdpAddr}\nÚltima consulta HTTP: ${Shared.lastHttp}"
        startBtn.text = if (Shared.running) "Parar" else "Iniciar"
        lockBtn.text = if (Shared.estimator.locked) "Destravar corpo (travado)" else "Travar corpo"
        val id = Shared.avatarId
        avatarTv.text = if (id.isEmpty()) "Avatar: (troque de avatar no VRChat pra receber o ID)"
        else "Avatar: $id\nPerfil: ${if (Shared.activeProfile != null) "salvo" else "padrão"}"
        ui.postDelayed({ tick() }, 500)
    }

    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }
}
