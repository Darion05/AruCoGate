package com.arucogate

import kotlin.math.cos
import kotlin.math.sin

// COMPILED BY PATH by tools/recognition-eval (build.gradle.kts) and by the androidTest source set (app/build.gradle.kts, copied by the
// sharedIrChecker task). Keep this file free of JUnit and Android imports, and do not move or rename it without updating both.

/**
 * Builds synthetic detection results (markers + wire segments) for graph tests.
 *
 * Coordinates for a block are given in its own marker axes, in marker-side units:
 * origin = marker centre, x = +right (TL->TR), y = +down (TL->BL). This matches how
 * attachToGates/pinPosition interpret a marker, so rotated blocks are tested the same way.
 */
const val SIDE = 80f

class Block(val id: Int, val cx: Float, val cy: Float, rotDeg: Float = 0f, val s: Float = SIDE) {
    private val c = cos(Math.toRadians(rotDeg.toDouble())).toFloat()
    private val sn = sin(Math.toRadians(rotDeg.toDouble())).toFloat()

    /** Image point of local block coordinates (lx, ly), in marker-side units. */
    fun p(lx: Float, ly: Float) = Pt(cx + s * (lx * c - ly * sn), cy + s * (lx * sn + ly * c))

    val marker: Marker
        get() = Marker(id, listOf(p(-.5f, -.5f), p(.5f, -.5f), p(.5f, .5f), p(-.5f, .5f)).flatMap { listOf(it.x, it.y) })

    // Wire ends just outside the marker, pointing head-on at it. A/B are 0.6 s apart: at the
    // provisional BlockTemplate spacing (0.5 s = LINK_GAP) parallel A/B wires would touch and merge.
    val inA get() = p(-0.85f, -0.3f)
    val inB get() = p(-0.85f, 0.3f)
    val inOnly get() = p(-0.85f, 0f)
    val out get() = p(0.85f, 0f)
}

/** A polyline as consecutive segments (one physical wire, possibly bent). */
fun wire(vararg pts: Pt): List<Segment> = pts.toList().zipWithNext { a, b -> Segment(a.x, a.y, b.x, b.y) }

/** Straight input wire with a free end 3 sides to the left of [end]'s block. */
fun inputWire(b: Block, pin: Int): List<Segment> = when {
    Gate.fromMarkerId(b.id)!!.inputs == 1 -> wire(b.p(-3f, 0f), b.inOnly)
    pin == 0 -> wire(b.p(-3f, -0.3f), b.inA)
    else -> wire(b.p(-3f, 0.3f), b.inB)
}

/** Straight output wire with a free end 3 sides to the right. */
fun outputWire(b: Block): List<Segment> = wire(b.out, b.p(3f, 0f))

/** Every pin of [b] wired to its own free-ended wire. */
fun fullyWired(b: Block): List<Segment> =
    (0 until Gate.fromMarkerId(b.id)!!.inputs).flatMap { inputWire(b, it) } + outputWire(b)

/** Bent wire from [a]'s output to [b]'s input [pin] via two elbows. */
fun link(a: Block, b: Block, pin: Int): List<Segment> {
    val end = when {
        Gate.fromMarkerId(b.id)!!.inputs == 1 -> b.inOnly
        pin == 0 -> b.inA
        else -> b.inB
    }
    val midX = (a.out.x + end.x) / 2
    return wire(a.out, Pt(midX, a.out.y), Pt(midX, end.y), end)
}

fun frame(blocks: List<Block>, segments: List<Segment>) =
    FrameMarkers(blocks.map { it.marker }, 4000, 3000, segments)

// ---------------------------------------------------------------------------
// Minimal JSON parser (tests only), so the IR text itself is checked, not just the model.
// ---------------------------------------------------------------------------
object Json {
    fun parse(text: String): Any? = Parser(text).run { val v = value(); ws(); require(i == t.length) { "trailing data at $i" }; v }

    private class Parser(val t: String) {
        var i = 0
        fun ws() { while (i < t.length && t[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            return when (t[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> num()
            }
        }
        fun lit(w: String, v: Any?): Any? { require(t.startsWith(w, i)) { "bad literal at $i" }; i += w.length; return v }
        fun num(): Number {
            val st = i
            while (i < t.length && (t[i].isDigit() || t[i] in "+-.eE")) i++
            val s = t.substring(st, i)
            return s.toLongOrNull() ?: s.toDouble()
        }
        fun str(): String {
            i++
            val sb = StringBuilder()
            while (t[i] != '"') {
                if (t[i] == '\\') {
                    i++
                    when (t[i]) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                        'u' -> { sb.append(t.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                        else -> sb.append(t[i])
                    }
                } else sb.append(t[i])
                i++
            }
            i++
            return sb.toString()
        }
        fun arr(): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (t[i] == ']') { i++; return out }
            while (true) { out += value(); ws(); if (t[i] == ',') i++ else { require(t[i] == ']'); i++; return out } }
        }
        fun obj(): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (t[i] == '}') { i++; return out }
            while (true) {
                ws(); val k = str(); ws(); require(t[i] == ':'); i++
                out[k] = value(); ws()
                if (t[i] == ',') i++ else { require(t[i] == '}'); i++; return out }
            }
        }
    }
}

/**
 * Checks Circuit Graph IR v1 as agreed with P8B (example IR + SRS P8B-FR-01, VR-02, VR-03):
 * root fields and order, field types, ID patterns and uniqueness, approved gate types,
 * and that every edge endpoint resolves to an existing node/port with a legal terminal.
 * Returns the parsed root object.
 */
@Suppress("UNCHECKED_CAST")
fun assertIrV1(text: String): Map<String, Any?> {
    val root = Json.parse(text) as Map<String, Any?>
    check(root.keys.toList() == listOf("irVersion", "entityName", "ports", "nodes", "edges")) { "root keys ${root.keys}" }
    check(root["irVersion"].let { it is Number && it.toDouble() == 1.0 && !it.toString().contains('.') }) { "irVersion must be the integer 1, was ${root["irVersion"]}" }
    check((root["entityName"] as String).isNotEmpty())
    val ports = root["ports"] as List<Map<String, Any?>>
    val nodes = root["nodes"] as List<Map<String, Any?>>
    val edges = root["edges"] as List<Map<String, Any?>>

    val portDir = HashMap<String, String>()
    ports.forEach {
        check(it.keys.toList() == listOf("name", "direction", "width")) { "port keys ${it.keys}" }
        val name = it["name"] as String
        check(Regex("^(in_[a-z]|in_x[0-9]+|out_z[0-9]*)$").matches(name)) { "port name $name" }
        check(it["direction"] in setOf("IN", "OUT"))
        check((it["width"] as Number).toInt() == 1)
        check(portDir.put(name, it["direction"] as String) == null) { "duplicate port $name" }
        check(name.startsWith("in_") == (it["direction"] == "IN")) { "port $name direction" }
    }
    val approved = setOf("AND", "OR", "NOT", "NAND", "NOR", "XOR")
    val nodeType = HashMap<String, String>()
    nodes.forEachIndexed { k, it ->
        check(it.keys.toList() == listOf("id", "type")) { "node keys ${it.keys}" }
        check(it["id"] == "node_${k + 1}") { "node id ${it["id"]}" }
        check(it["type"] in approved) { "type ${it["type"]}" }
        nodeType[it["id"] as String] = it["type"] as String
    }
    edges.forEachIndexed { k, e ->
        check(e.keys.toList() == listOf("id", "sourceNodeId", "sourcePort", "targetNodeId", "targetPort", "signalName")) { "edge keys ${e.keys}" }
        check(e["id"] == "edge_${k + 1}") { "edge id ${e["id"]}" }
        val src = e["sourceNodeId"] as String
        val dst = e["targetNodeId"] as String
        if (src.startsWith("PORT:")) {
            val p = src.removePrefix("PORT:")
            check(portDir[p] == "IN") { "edge ${e["id"]}: source port $p" }
            check(e["sourcePort"] == "out")
            check(e["signalName"] == p) { "port edge signal ${e["signalName"]}" }
        } else {
            check(src in nodeType) { "edge ${e["id"]}: unknown source $src" }
            check(e["sourcePort"] == "Z")
        }
        if (dst.startsWith("PORT:")) {
            val p = dst.removePrefix("PORT:")
            check(portDir[p] == "OUT") { "edge ${e["id"]}: target port $p" }
            check(e["targetPort"] == "in")
        } else {
            val type = nodeType[dst] ?: error("edge ${e["id"]}: unknown target $dst")
            val legal = if (type == "NOT") setOf("A") else setOf("A", "B")
            check(e["targetPort"] in legal) { "edge ${e["id"]}: pin ${e["targetPort"]} on $type" }
        }
        check(!(src.startsWith("PORT:") && dst.startsWith("PORT:"))) { "port-to-port edge" }
        val sig = e["signalName"] as String
        if (!src.startsWith("PORT:") && !dst.startsWith("PORT:")) check(Regex("^sig_[0-9]+$").matches(sig)) { "signal $sig" }
    }
    // One signal name per electrical net (SRS VR-11): every edge from one source terminal (a circuit input, or a gate's Z)
    // carries the same name, whether it ends at a gate input or at a circuit output. A gate net that loads a gate input is
    // sig_<n> for ALL its edges, the branch to a circuit output included; a gate net that only feeds circuit outputs carries
    // the name of its first output port.
    edges.groupBy { (it["sourceNodeId"] as String) + "." + (it["sourcePort"] as String) }.forEach { (source, es) ->
        val names = es.map { it["signalName"] as String }.toSet()
        check(names.size == 1) { "net $source has several names $names" }
        if (!source.startsWith("PORT:")) {
            val hasGateLoad = es.any { !(it["targetNodeId"] as String).startsWith("PORT:") }
            val name = names.single()
            if (hasGateLoad) check(Regex("^sig_[0-9]+$").matches(name)) { "net $source feeds a gate, its name $name must be sig_<n>" }
            else check(name == (es.first()["targetNodeId"] as String).removePrefix("PORT:")) { "net $source only feeds outputs, its name $name must be its first output port's" }
        }
    }
    return root
}

/** Compact edge description for assertions: "src.port->dst.port@signal". */
@Suppress("UNCHECKED_CAST")
fun edgeStrings(root: Map<String, Any?>): List<String> =
    (root["edges"] as List<Map<String, Any?>>).map {
        "${it["sourceNodeId"]}.${it["sourcePort"]}->${it["targetNodeId"]}.${it["targetPort"]}@${it["signalName"]}"
    }

@Suppress("UNCHECKED_CAST")
fun portStrings(root: Map<String, Any?>): List<String> =
    (root["ports"] as List<Map<String, Any?>>).map { "${it["name"]}:${it["direction"]}" }
