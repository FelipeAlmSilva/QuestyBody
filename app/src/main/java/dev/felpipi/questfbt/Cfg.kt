package dev.felpipi.questfbt

import org.json.JSONArray
import org.json.JSONObject

/** All user settings. A profile is just one of these saved as JSON. */
class Cfg {
    var height = 1.68f
    var stepLen = 1f
    var footLift = 1f
    var stepSpeed = 1f
    var stance = 1f
    var lean = 1f
    var knees = false     // joelhos/cotovelos estimados distorcem o IK do VRChat; ligue só se precisar
    var chest = true
    var elbows = false
    var dance = false
    var sendParams = true
    var lockDist = 1.0f
    var poseHip = 0f      // metros, ajusta a altura do quadril nas poses
    var poseLeg = 1f      // alcance das pernas nas poses
    var poseSpread = 1f   // abertura dos joelhos/pés nas poses
    var chestReact = 0f   // reação do peito à proximidade das mãos
    var smoothPoses = true  // suaviza a troca entre poses (evita o 'snap')
    var poseBlend = 0.5f    // duração da suavização, em segundos
    // moves: 0 kick, 1 high kick, 2 spin hop, 3 stomp, 4 crossed ankles
    // gesture: 0 off, 1 fist, 2 open, 3 point, 4 victory, 5 rock, 6 gun, 7 thumbs
    val moveGesture = intArrayOf(0, 0, 0, 0, 0)
    val moveHand = intArrayOf(1, 1, 1, 1, 1) // 0 left, 1 right

    fun toJson(): String {
        val o = JSONObject()
        o.put("height", height.toDouble()); o.put("stepLen", stepLen.toDouble())
        o.put("footLift", footLift.toDouble()); o.put("stepSpeed", stepSpeed.toDouble())
        o.put("stance", stance.toDouble()); o.put("lean", lean.toDouble())
        o.put("knees", knees); o.put("chest", chest); o.put("elbows", elbows)
        o.put("dance", dance); o.put("sendParams", sendParams); o.put("lockDist", lockDist.toDouble())
        o.put("poseHip", poseHip.toDouble()); o.put("poseLeg", poseLeg.toDouble())
        o.put("poseSpread", poseSpread.toDouble()); o.put("chestReact", chestReact.toDouble())
        o.put("smoothPoses", smoothPoses); o.put("poseBlend", poseBlend.toDouble())
        o.put("ver", 2)
        o.put("mg", JSONArray(moveGesture.toList())); o.put("mh", JSONArray(moveHand.toList()))
        return o.toString()
    }

    fun fromJson(s: String) {
        val o = try { JSONObject(s) } catch (e: Exception) { return }
        // Perfis são dados externos: rejeita NaN/infinito e limita valores extremos
        // antes que cheguem à cinemática inversa.
        fun f(k: String, d: Float, min: Float, max: Float): Float {
            val value = o.optDouble(k, d.toDouble()).toFloat()
            return if (value.isFinite()) value.coerceIn(min, max) else d
        }
        height = f("height", 1.68f, 0.8f, 2.5f)
        stepLen = f("stepLen", 1f, 0.25f, 2.5f)
        footLift = f("footLift", 1f, 0f, 2.5f)
        stepSpeed = f("stepSpeed", 1f, 0.25f, 3f)
        stance = f("stance", 1f, 0.3f, 2f)
        lean = f("lean", 1f, 0f, 2f)
        knees = o.optBoolean("knees", false); chest = o.optBoolean("chest", true)
        elbows = o.optBoolean("elbows", false); dance = o.optBoolean("dance", false)
        sendParams = o.optBoolean("sendParams", true); lockDist = f("lockDist", 1f, 0.2f, 3f)
        poseHip = f("poseHip", 0f, -0.3f, 0.3f)
        poseLeg = f("poseLeg", 1f, 0.3f, 2f)
        poseSpread = f("poseSpread", 1f, 0.3f, 2f)
        chestReact = f("chestReact", 0f, 0f, 1f)
        smoothPoses = o.optBoolean("smoothPoses", true)
        poseBlend = f("poseBlend", 0.5f, 0.05f, 2f)
        if (o.optInt("ver", 0) < 2) { knees = false; elbows = false; chestReact = 0f } // migra perfis antigos
        o.optJSONArray("mg")?.let { for (i in 0 until minOf(5, it.length())) moveGesture[i] = it.optInt(i).coerceIn(0, 7) }
        o.optJSONArray("mh")?.let { for (i in 0 until minOf(5, it.length())) moveHand[i] = it.optInt(i, 1).coerceIn(0, 1) }
    }
}
