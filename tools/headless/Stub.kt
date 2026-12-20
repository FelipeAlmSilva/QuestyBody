package org.json
class JSONArray(c: Collection<*>? = null) {
    val l = ArrayList<Any?>(c ?: emptyList<Any?>())
    fun length() = l.size
    fun optInt(i: Int, d: Int = 0) = (l.getOrNull(i) as? Number)?.toInt() ?: d
}
class JSONObject(s: String? = null) {
    val m = HashMap<String, Any?>()
    fun put(k: String, v: Any?): JSONObject { m[k] = v; return this }
    fun optDouble(k: String, d: Double) = (m[k] as? Number)?.toDouble() ?: d
    fun optBoolean(k: String, d: Boolean) = (m[k] as? Boolean) ?: d
    fun optInt(k: String, d: Int) = (m[k] as? Number)?.toInt() ?: d
    fun optJSONArray(k: String) = m[k] as? JSONArray
}
