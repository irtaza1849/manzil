package com.irtaza.manzil.data

import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/**
 * The COLREGs rule table (content/v3/colregs.json, made by Manzil Studio from Rules 21-37).
 * Every ROR picture is drawn from it, so pictures and drills always agree with the rules.
 */
object Colregs {
    data class Light(val arc: String, val colour: String, val y: Float, val x: Float, val flash: Boolean, val note: String)
    data class Vessel(val id: String, val name: String, val rule: String, val lights: List<Light>, val shapes: List<String>, val sound: String, val category: String, val note: String)
    data class Signal(val id: String, val pattern: String, val meaning: String, val rule: String)
    data class Situation(val id: String, val rule: String, val own: Float, val other: Float, val otherBearing: Float, val action: String)
    data class Table(
        val arcs: Map<String, Pair<Float, Float>>, val vessels: List<Vessel>, val signals: List<Signal>,
        val situations: List<Situation>, val shapes: Map<String, String>, val source: String,
    ) {
        fun vessel(id: String) = vessels.firstOrNull { it.id == id }
        fun signal(id: String) = signals.firstOrNull { it.id == id }
        fun situation(id: String) = situations.firstOrNull { it.id == id }
    }

    /** Rule 21 arcs, used if the table file is missing. */
    val DEFAULT_ARCS = mapOf(
        "masthead" to (247.5f to 112.5f), "starboard" to (0f to 112.5f), "port" to (247.5f to 360f),
        "stern" to (112.5f to 247.5f), "towing" to (112.5f to 247.5f), "all" to (0f to 360f),
    )

    fun parse(o: JSONObject): Table {
        val arcs = o.optJSONObject("arcs")?.let { a -> a.keys().asSequence().associateWith { k -> a.getJSONArray(k).let { it.getDouble(0).toFloat() to it.getDouble(1).toFloat() } } } ?: DEFAULT_ARCS
        val vessels = o.optJSONArray("vessels")?.let { arr ->
            List(arr.length()) { i ->
                val v = arr.getJSONObject(i)
                val ls = v.getJSONArray("lights")
                val sh = v.optJSONArray("shapes")
                Vessel(
                    v.getString("id"), v.getString("name"), v.optString("rule"),
                    List(ls.length()) { j -> ls.getJSONObject(j).let { l -> Light(l.getString("arc"), l.getString("colour"), l.getDouble("y").toFloat(), l.optDouble("x", 0.0).toFloat(), l.optBoolean("flash"), l.optString("note")) } },
                    if (sh == null) emptyList() else List(sh.length()) { sh.getString(it) }, v.optString("sound"), v.optString("category"), v.optString("note"),
                )
            }
        } ?: emptyList()
        val signals = o.optJSONArray("signals")?.let { a -> List(a.length()) { a.getJSONObject(it).let { s -> Signal(s.getString("id"), s.getString("pattern"), s.getString("meaning"), s.optString("rule")) } } } ?: emptyList()
        val situations = o.optJSONArray("situations")?.let { a ->
            List(a.length()) { a.getJSONObject(it).let { s -> Situation(s.getString("id"), s.optString("rule"), s.optDouble("own").toFloat(), s.optDouble("other").toFloat(), s.optDouble("otherBearing").toFloat(), s.optString("action")) } }
        } ?: emptyList()
        val shapes = o.optJSONObject("shapes")?.let { s -> s.keys().asSequence().associateWith { s.getString(it) } } ?: emptyMap()
        return Table(arcs, vessels, signals, situations, shapes, o.optString("source"))
    }

    fun norm(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    /** True when an observer at relative bearing [rel] (from the vessel's bow, clockwise) sees a light on this arc. Arc ends count. */
    fun inArc(arc: Pair<Float, Float>, rel: Float): Boolean {
        val (a, b) = arc
        val r = norm(rel)
        return if (a < b) (r in a..b) || (r == 0f && b == 360f) else (r >= a || r <= b)
    }

    fun visible(t: Table, v: Vessel, rel: Float): List<Light> = v.lights.filter { inArc(t.arcs[it.arc] ?: (0f to 360f), rel) }

    /** "white, red, green": what is seen, top to bottom. Same words as the Studio's game packs. */
    fun describe(lights: List<Light>): String =
        if (lights.isEmpty()) "no lights" else lights.sortedByDescending { it.y }.joinToString(", ") { (if (it.flash) "flashing " else "") + it.colour }

    fun aspectName(rel: Float): String {
        val r = norm(rel)
        return when {
            r < 10f || r > 350f -> "bow (head-on)"
            r < 112.5f -> "starboard side"
            r <= 247.5f -> "stern"
            else -> "port side"
        }
    }

    /**
     * Where a point of the ship (fore-aft x, athwartships y; starboard positive) appears left-right
     * to an observer at relative bearing [rel]. Head-on, the starboard light shows on the observer's left.
     */
    fun screenX(x: Float, y: Float, rel: Float): Float {
        val t = Math.toRadians(rel.toDouble())
        return (x * sin(t) - y * cos(t)).toFloat()
    }

    /** Sidelights sit at the ship's sides; others on the centreline. [i] is the light's place in the vessel's list. */
    fun lateral(l: Light, i: Int): Float = when (l.arc) {
        "port" -> -0.3f
        "starboard" -> 0.3f
        else -> when {
            l.note.contains("obstructed") -> -0.3f
            l.note.contains("pass") -> 0.3f
            l.note.contains("yardarm") -> if (i % 2 == 0) 0.45f else -0.45f
            else -> 0f
        }
    }

    /** Pattern letters: s short blast (1 s), P prolonged (4-6 s), B bell, G gong, digits are bell strokes. */
    fun patternWords(p: String): String = p.map {
        when (it) { 's' -> "short"; 'P' -> "prolonged"; 'B' -> "rapid bell"; 'G' -> "gong"; in '0'..'9' -> "$it bell strokes"; else -> it.toString() }
    }.joinToString(", ")
}
