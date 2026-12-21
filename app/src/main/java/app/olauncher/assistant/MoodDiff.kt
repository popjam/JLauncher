package app.olauncher.assistant

import org.json.JSONArray
import org.json.JSONObject

internal object MoodDiff {

    object Conflict : Exception()

    val BY_ID = listOf("stats", "supplements")

    private class Norm(val json: JSONObject, val orders: Map<String, List<String>>)

    private fun normalize(src: JSONObject): Norm {
        val json = JSONObject(src.toString())
        val orders = mutableMapOf<String, List<String>>()
        BY_ID.forEach { key ->
            val a = json.optJSONArray(key) ?: JSONArray()
            val o = JSONObject()
            val ids = mutableListOf<String>()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { e -> e.optString("id").takeIf { it.isNotEmpty() }?.let { o.put(it, e); ids += it } }
            json.put(key, o)
            orders[key] = ids
        }
        return Norm(json, orders)
    }

    private fun same(a: Any?, b: Any?) = AssistantRules.canonical(a) == AssistantRules.canonical(b)

    fun diff(before: JSONObject, after: JSONObject): JSONArray {
        val b = normalize(before)
        val a = normalize(after)
        val out = JSONArray()
        fun walk(path: List<String>, bv: Any?, av: Any?) {
            if (same(bv, av)) return
            if (bv is JSONObject && av is JSONObject) {
                (bv.keys().asSequence() + av.keys().asSequence()).toSet().forEach { k -> walk(path + k, bv.opt(k), av.opt(k)) }
                return
            }
            val e = JSONObject().put("p", JSONArray(path))
            if (bv != null) e.put("b", bv)
            if (av != null) e.put("a", av)
            if (path.size == 2 && path[0] in BY_ID) b.orders[path[0]]?.indexOf(path[1])?.takeIf { it >= 0 }?.let { e.put("i", it) }
            out.put(e)
        }
        walk(emptyList(), b.json, a.json)
        return out
    }

    fun apply(diff: JSONArray, current: JSONObject): JSONObject {
        val n = normalize(current)
        val orders = n.orders.mapValues { it.value.toMutableList() }
        val entries = (0 until diff.length()).map { diff.getJSONObject(it) }
        fun path(e: JSONObject) = e.getJSONArray("p").let { p -> (0 until p.length()).map { p.getString(it) } }
        fun at(p: List<String>): Any? {
            var node: Any? = n.json
            p.forEach { k -> node = (node as? JSONObject)?.opt(k) }
            return node
        }
        entries.forEach { e -> if (!same(at(path(e)), e.opt("a"))) throw Conflict }
        entries.forEach { e ->
            val p = path(e)
            var node = n.json
            p.dropLast(1).forEach { k -> node = node.optJSONObject(k) ?: JSONObject().also { node.put(k, it) } }
            val last = p.last()
            if (e.has("b")) node.put(last, e.get("b")) else node.remove(last)
            if (p.size == 2 && p[0] in BY_ID) {
                val order = orders.getValue(p[0])
                if (e.has("b") && last !in order) order.add(e.optInt("i", order.size).coerceIn(0, order.size), last)
                if (!e.has("b")) order.remove(last)
            }
        }
        val out = n.json
        BY_ID.forEach { key ->
            val o = out.optJSONObject(key) ?: JSONObject()
            val ids = orders.getValue(key).filter { o.has(it) } + o.keys().asSequence().filter { it !in orders.getValue(key) }.toList()
            if (ids.isEmpty() && !current.has(key)) out.remove(key) else out.put(key, JSONArray(ids.map { o.get(it) }))
        }
        return out
    }
}
