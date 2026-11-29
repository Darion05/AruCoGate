package com.arucogate

import kotlin.math.abs
import kotlin.math.hypot

fun Marker.sideLength(): Float {
    var sum = 0f
    for (i in 0..3) {
        val j = (i + 1) % 4
        sum += hypot(corners[j * 2] - corners[i * 2], corners[j * 2 + 1] - corners[i * 2 + 1])
    }
    return sum / 4f
}

private enum class Side { INPUT, OUTPUT }
private data class Attach(val gateIdx: Int, val side: Side, val pin: Int)

private fun distPointToSegment(px: Float, py: Float, s: Segment): Float {
    val dx = s.x2 - s.x1
    val dy = s.y2 - s.y1
    val len2 = dx * dx + dy * dy
    val t = if (len2 == 0f) 0f
    else (((px - s.x1) * dx + (py - s.y1) * dy) / len2).coerceIn(0f, 1f)
    return hypot(px - (s.x1 + t * dx), py - (s.y1 + t * dy))
}

// Two line pieces belong to the same wire if an end of one is within tol of the other
private fun segmentsTouch(a: Segment, b: Segment, tol: Float): Boolean =
    distPointToSegment(a.x1, a.y1, b) <= tol || distPointToSegment(a.x2, a.y2, b) <= tol ||
            distPointToSegment(b.x1, b.y1, a) <= tol || distPointToSegment(b.x2, b.y2, a) <= tol

private const val PIN_END = 1.3f   // marker sides from the centre: a wire end this close, head-on, ends at a pin

private fun segEnd(s: Segment, k: Int) = if (k == 0) Pt(s.x1, s.y1) else Pt(s.x2, s.y2)

// Not roughly parallel (more than about 20 degrees apart): a corner or a junction, not the twin edge of one line
private fun crossing(a: Segment, b: Segment): Boolean {
    val la = hypot(a.x2 - a.x1, a.y2 - a.y1)
    val lb = hypot(b.x2 - b.x1, b.y2 - b.y1)
    if (la == 0f || lb == 0f) return false
    val cos = abs(((a.x2 - a.x1) * (b.x2 - b.x1) + (a.y2 - a.y1) * (b.y2 - b.y1)) / (la * lb))
    return cos < 0.94f
}

/**
 * Groups pieces into wires. A gap of up to [tol] (LINK_GAP) is bridged only from a dangling end. An end that is
 * already a corner or a junction of its own wire (another piece meets it at an angle), or that ends at a gate pin
 * (points head-on at a marker from at most PIN_END sides away), joins another piece only when it really touches it
 * (JOIN_TOL).
 * Otherwise the corner of a wire entering pin B, or the end of that wire at the pin, would join the parallel wire
 * entering pin A only 0.6 marker sides away (SRS 1.3.1.8: separate nets must not touch, and here they do not).
 * Gaps along one straight wire are closed before this, by WireDetect (mergeCollinear, extendAlongInk).
 */
private fun groupSegments(segs: List<Segment>, tol: Float, markers: List<Marker> = emptyList()): List<List<Segment>> {
    val strict = tol * WireTuning.JOIN_TOL / WireTuning.LINK_GAP
    fun atPin(seg: Segment, k: Int): Boolean {
        val e = segEnd(seg, k)
        val o = segEnd(seg, 1 - k)
        val hx = e.x - o.x
        val hy = e.y - o.y
        val hl = hypot(hx, hy)
        if (hl == 0f) return false
        return markers.any { m ->
            val (cx, cy) = m.center()
            val tx = cx - e.x
            val ty = cy - e.y
            val dist = hypot(tx, ty)
            // at the pin itself (wire ends sit about 0.85-1 side from the centre), not a gap in a wire between
            // two close gates, which also points at a gate within its reach
            dist > 0f && dist <= PIN_END * m.sideLength() &&
                (hx * tx + hy * ty) / (hl * dist) >= WireTuning.HEAD_ON_COS
        }
    }
    val anchored = Array(segs.size) { i ->
        BooleanArray(2) { k ->
            val e = segEnd(segs[i], k)
            atPin(segs[i], k) ||
                segs.indices.any { j -> j != i && crossing(segs[i], segs[j]) && distPointToSegment(e.x, e.y, segs[j]) <= strict }
        }
    }
    fun links(i: Int, j: Int): Boolean {
        for ((a, b) in listOf(i to j, j to i)) for (k in 0..1) {
            val e = segEnd(segs[a], k)
            val d = distPointToSegment(e.x, e.y, segs[b])
            if (d <= strict || (d <= tol && !anchored[a][k])) return true
        }
        return false
    }
    val parent = IntArray(segs.size) { it }
    fun find(i: Int): Int {
        var x = i
        while (parent[x] != x) {
            parent[x] = parent[parent[x]]; x = parent[x]
        }
        return x
    }
    for (i in segs.indices) for (j in i + 1 until segs.size) {
        if (links(i, j)) parent[find(i)] = find(j)
    }
    return segs.indices.groupBy { find(it) }.values.map { idxs -> idxs.map { segs[it] } }
}

// Pieces of one wire that really meet (within JOIN_TOL): a stricter grouping than groupSegments, used to tell one
// branching wire from two separate wires that are only close together.
private fun joinedPieces(group: List<Segment>, s: Float): IntArray {
    val tol = WireTuning.JOIN_TOL * s
    val parent = IntArray(group.size) { it }
    fun find(i: Int): Int {
        var x = i
        while (parent[x] != x) {
            parent[x] = parent[parent[x]]; x = parent[x]
        }
        return x
    }
    for (i in group.indices) for (j in i + 1 until group.size) {
        if (segmentsTouch(group[i], group[j], tol)) parent[find(i)] = find(j)
    }
    return IntArray(group.size) { find(it) }
}

// Which gates does this wire reach, and on which side / pin?
// A wire only counts if one of its ends points head-on at the marker. Normally one attachment per gate (the end
// closest to the marker). One wire may also reach BOTH inputs of a two-input gate (tied inputs, or one output
// feeding both pins, SRS 1.3.1.8): the second pin counts only when its end is joined to the first pin's end by
// pieces that really meet (JOIN_TOL), so two separate parallel wires that merely lie close are not taken as tied.
private fun attachToGates(group: List<Segment>, gates: List<Pair<Marker, Gate>>): List<Attach> {
    val result = ArrayList<Attach>()
    val joined by lazy { joinedPieces(group, gates.map { it.first.sideLength() }.sorted()[gates.size / 2]) }
    for ((gi, pair) in gates.withIndex()) {
        val (m, gate) = pair
        val (cx, cy) = m.center()
        val reach = (WireTuning.GATE_REACH + WireTuning.LINK_GAP) * m.sideLength()
        // The marker's own axes: top-left -> top-right is "right", top-left -> bottom-left is "down"
        val rx = m.corners[2] - m.corners[0]
        val ry = m.corners[3] - m.corners[1]
        val dnx = m.corners[6] - m.corners[0]
        val dny = m.corners[7] - m.corners[1]

        // Closest head-on end for each (side, pin), with the piece it belongs to
        val best = HashMap<Pair<Side, Int>, Pair<Float, Int>>()
        for ((si, seg) in group.withIndex()) {
            for (k in 0..1) {
                val ex = if (k == 0) seg.x1 else seg.x2   // end being tested
                val ey = if (k == 0) seg.y1 else seg.y2
                val ox = if (k == 0) seg.x2 else seg.x1   // the other end
                val oy = if (k == 0) seg.y2 else seg.y1
                val tx = cx - ex                          // end -> marker centre
                val ty = cy - ey
                val dist = hypot(tx, ty)
                if (dist == 0f || dist > reach) continue
                val hx = ex - ox                          // direction the wire is heading
                val hy = ey - oy
                val hl = hypot(hx, hy)
                if (hl == 0f) continue
                val cos = (hx * tx + hy * ty) / (hl * dist)
                if (cos < WireTuning.HEAD_ON_COS) continue // passes by sideways: not a connection

                val lx = (-tx * rx + -ty * ry) / hypot(rx, ry)      // > 0 = right side
                val ly = (-tx * dnx + -ty * dny) / hypot(dnx, dny)  // < 0 = upper half
                val side = if (lx > 0) Side.OUTPUT else Side.INPUT
                val pin = if (side == Side.INPUT && gate.inputs == 2) (if (ly < 0) 0 else 1) else 0
                val key = side to pin
                if (dist < (best[key]?.first ?: Float.MAX_VALUE)) best[key] = dist to si
            }
        }
        if (best.isEmpty()) continue

        val first = best.minByOrNull { it.value.first }!!
        val other = best[Side.INPUT to 1 - first.key.second]
        if (gate.inputs == 2 && first.key.first == Side.INPUT && other != null &&
            joined[other.second] == joined[first.value.second]) {
            result += Attach(gi, Side.INPUT, 0)   // both pins, always A then B, so the IR order does not
            result += Attach(gi, Side.INPUT, 1)   // depend on which end happens to be closer
        } else {
            result += Attach(gi, first.key.first, first.key.second)
        }
    }
    return result
}

// Open ends of a wire: ends at least FREE_END_CLEAR from every other piece of the wire and out of every gate's
// reach. A corner or a small gap between pieces is not an open end.
private fun openEnds(group: List<Segment>, gates: List<Pair<Marker, Gate>>, s: Float): List<Pt> {
    val clear = WireTuning.FREE_END_CLEAR * s
    val out = ArrayList<Pt>()
    for ((i, seg) in group.withIndex()) {
        for ((x, y) in listOf(seg.x1 to seg.y1, seg.x2 to seg.y2)) {
            if (group.withIndex().any { (j, o) -> j != i && distPointToSegment(x, y, o) < clear }) continue
            val nearGate = gates.any { (m, _) ->
                val (cx, cy) = m.center()
                hypot(x - cx, y - cy) <= (WireTuning.GATE_REACH + WireTuning.LINK_GAP) * m.sideLength()
            }
            if (!nearGate) out += Pt(x, y)
        }
    }
    return out
}

fun relevantSegments(segments: List<Segment>, markers: List<Marker>): List<Segment> {
    val gates = gatesLeftToRight(markers)
    if (gates.isEmpty()) return emptyList()
    val s = gates.map { it.first.sideLength() }.sorted()[gates.size / 2]
    return groupSegments(segments, WireTuning.LINK_GAP * s, gates.map { it.first })
        .filter { attachToGates(it, gates).isNotEmpty() }
        .flatten()
}

// ---------------------------------------------------------------------------
// Circuit graph extraction.
//
// One CircuitGraph is built per photo and is the only source for the review overlay,
// the counts/warnings shown to the user and the exported IR (toIrJson). Nothing is
// invented: a primary port exists only where a detected wire has a free end, and
// missing or conflicting connections are recorded as GraphIssues.
// ---------------------------------------------------------------------------

private fun inPortName(i: Int) = "in_" + (if (i < 26) ('a' + i).toString() else "x$i")
private fun outPortName(i: Int) = if (i == 0) "out_z" else "out_z$i"
private fun pinName(pin: Int) = if (pin == 0) "A" else "B"

// Circuit Graph IR v1 naming (agreed with P8B)
private fun nodeId(gateIdx: Int) = "node_${gateIdx + 1}"
private fun portRef(portName: String) = "PORT:$portName"

// Pin location comes from BlockTemplate (GateLibrary.kt).
private fun pinPoint(m: Marker, gate: Gate, side: Side, pin: Int): Pt =
    pinPosition(m, gate, output = side == Side.OUTPUT, pin = pin)

// The wire end that is farthest from every gate it touches = the free end (circuit port).
private fun freeEnd(group: List<Segment>, centres: List<Pair<Float, Float>>): Pt {
    var best = Pt(group[0].x1, group[0].y1)
    var bestD = -1f
    for (s in group) for ((x, y) in listOf(s.x1 to s.y1, s.x2 to s.y2)) {
        val d = centres.minOf { (cx, cy) -> hypot(x - cx, y - cy) }
        if (d > bestD) { bestD = d; best = Pt(x, y) }
    }
    return best
}

/** A detected wire that touches at least one gate. [index] follows detection order. */
private class Wire(val index: Int, val group: List<Segment>, val attaches: List<Attach>) {
    val outs = attaches.filter { it.side == Side.OUTPUT }
    val ins = attaches.filter { it.side == Side.INPUT }
}

fun extractCircuit(frame: FrameMarkers): CircuitGraph {
    val gates = gatesLeftToRight(frame.markers)
    val nodes = gates.mapIndexed { gi, (m, g) -> GraphNode(nodeId(gi), g, m) }
    if (gates.isEmpty()) return CircuitGraph(nodes, emptyList(), emptyList(), emptyList())

    fun pin(a: Attach) = gates[a.gateIdx].let { (m, g) -> pinPoint(m, g, a.side, a.pin) }
    fun label(gi: Int) = "${nodeId(gi)} (${gates[gi].second.name})"
    fun inLabel(gi: Int, p: Int) =
        if (gates[gi].second.inputs == 1) "The input of ${label(gi)}" else "Input ${pinName(p)} of ${label(gi)}"

    val s = gates.map { it.first.sideLength() }.sorted()[gates.size / 2]
    // Everything below that is ordered or numbered (signals, ports, edges) must not depend on the order the wires were
    // detected in, or on how the board is turned in the photo. Wires are put in an order that comes from the circuit:
    // by the gate pins they drive and feed, and only as a last resort by position in the circuit's own frame.
    val board = boardFrame(frame.markers)
    fun pinKey(a: Attach) = a.gateIdx * 2 + a.pin
    fun centroid(w: Wire): Pair<Float, Float> {
        val n = w.group.size * 2f
        return w.group.sumOf { (it.x1 + it.x2).toDouble() }.toFloat() / n to w.group.sumOf { (it.y1 + it.y2).toDouble() }.toFloat() / n
    }
    val wires = groupSegments(frame.segments, WireTuning.LINK_GAP * s, gates.map { it.first })
        .map { it to attachToGates(it, gates) }
        .filter { it.second.isNotEmpty() }
        .map { (grp, att) -> Wire(0, grp, att.sortedWith(compareBy({ it.gateIdx }, { it.side }, { it.pin }))) }
        .sortedWith(compareBy<Wire>(
            { w -> w.outs.minOfOrNull(::pinKey) ?: -1 },
            { w -> w.ins.minOfOrNull(::pinKey) ?: -1 },
            { w -> centroid(w).let { board.along(it.first, it.second) } },
            { w -> centroid(w).let { board.across(it.first, it.second) } }
        ))
        .mapIndexed { i, w -> Wire(i, w.group, w.attaches) }

    // ---- classify each wire by what it touches ----
    val inputWires = wires.filter { it.outs.isEmpty() }                        // free end -> gate input(s)
    val outputWires = wires.filter { it.outs.size == 1 && it.ins.isEmpty() }   // gate output -> free end
    val nets = wires.filter { it.outs.isNotEmpty() && it.ins.isNotEmpty() }    // gate output(s) -> gate input(s)
    val noLoad = wires.filter { it.outs.size > 1 && it.ins.isEmpty() }        // outputs joined, no input

    // ---- primary ports: only real wires with a free end (no fallback ports) ----
    val sortedInputs = inputWires.sortedBy { w -> w.ins.minOf { it.gateIdx * 2 + it.pin } }
    // A wire from one gate output to gate inputs that also has an open end feeds a circuit output as well
    // (SRS 1.3.1.8: "a gate output feeding both another gate and a circuit output"). Wires with several
    // drivers are left as they are: they are reported as contention.
    val netOutputEnds = nets.filter { it.outs.size == 1 }
        .mapNotNull { w -> openEnds(w.group, gates, s).maxByOrNull { e -> gates.minOf { (m, _) -> m.center().let { (cx, cy) -> hypot(e.x - cx, e.y - cy) } } }?.let { w to it } }
        .toMap()
    val sortedOutputs = (outputWires + netOutputEnds.keys).sortedWith(compareBy({ it.outs[0].gateIdx }, { it.index }))
    val inPorts = sortedInputs.mapIndexed { i, w ->
        GraphPort(inPortName(i), PortDirection.IN, freeEnd(w.group, w.attaches.map { gates[it.gateIdx].first.center() }))
    }
    val outPorts = sortedOutputs.mapIndexed { i, w ->
        GraphPort(outPortName(i), PortDirection.OUT,
            netOutputEnds[w] ?: freeEnd(w.group, w.attaches.map { gates[it.gateIdx].first.center() }))
    }

    // ---- one signal name per electrical net (SRS VR-11) ----
    // A net is every wire attached to the same gate output, so wires that share a driving gate are grouped, and every edge of a
    // group carries ONE name, whether it ends at a gate input or at a circuit output. A group that loads a gate input is
    // sig_<n> for all its edges (the branch to a circuit output included, SRS P8A-FR-05); a group that only feeds circuit outputs
    // carries the name of its first output port, so the simplest circuit (a gate into one output) is unchanged. A wire driven
    // by a circuit input carries that input's name (below). Wires with several drivers (contention) form one group, so
    // P8B's VR-05 sees several outputs on one signal.
    val parent = IntArray(wires.size) { it }
    fun find(x: Int): Int { var r = x; while (parent[r] != r) r = parent[r]; return r }
    val firstWireOfGate = HashMap<Int, Int>()
    wires.forEachIndexed { i, w ->
        w.outs.forEach { o -> firstWireOfGate.putIfAbsent(o.gateIdx, i)?.let { parent[find(i)] = find(it) } }
    }
    val gateLoadGroups = nets.map { find(it.index) }.toSet()
    val groupNames = HashMap<Int, String>()
    var signalCount = 0
    wires.filter { it.outs.isNotEmpty() }.forEach { w ->
        val g = find(w.index)
        if (g in gateLoadGroups && g !in groupNames) groupNames[g] = "sig_${++signalCount}"
    }
    sortedOutputs.forEachIndexed { i, w -> groupNames.putIfAbsent(find(w.index), outPorts[i].name) }
    fun netName(w: Wire) = groupNames[find(w.index)] ?: ""

    // ---- edges: input-port edges, gate->gate edges, output-port edges ----
    val edges = ArrayList<GraphEdge>()
    fun addEdge(src: String, srcPort: String, dst: String, dstPort: String, sig: String, from: Pt, to: Pt, kind: ConnectionKind) {
        edges += GraphEdge("edge_${edges.size + 1}", src, srcPort, dst, dstPort, sig, from, to, kind)
    }
    sortedInputs.forEachIndexed { i, w ->
        val p = inPorts[i]
        w.ins.forEach { a -> addEdge(portRef(p.name), "out", nodeId(a.gateIdx), pinName(a.pin), p.name, p.freeEnd, pin(a), ConnectionKind.INPUT_PORT) }
    }
    // Every wire between gates is one VHDL signal. With more than one driver (contention) all
    // driver edges share that signal, so P8B's VR-05 sees several outputs driving it.
    nets.forEach { w ->
        val sig = netName(w)
        val kind = if (w.outs.size > 1) ConnectionKind.CONFLICT else ConnectionKind.GATE_TO_GATE
        w.outs.forEach { o -> w.ins.forEach { a -> addEdge(nodeId(o.gateIdx), "Z", nodeId(a.gateIdx), pinName(a.pin), sig, pin(o), pin(a), kind) } }
    }
    sortedOutputs.forEachIndexed { i, w ->
        val p = outPorts[i]
        val o = w.outs[0]
        addEdge(nodeId(o.gateIdx), "Z", portRef(p.name), "in", netName(w), pin(o), p.freeEnd, ConnectionKind.OUTPUT_PORT)
    }

    // ---- issues: nothing is hidden ----
    val issues = ArrayList<GraphIssue>()
    nets.filter { it.outs.size > 1 }.forEach { w ->
        val sig = netName(w)
        issues += GraphIssue(
            IssueKind.CONTENTION, w.outs.map { nodeId(it.gateIdx) },
            "Driver contention: the outputs of ${w.outs.joinToString(" and ") { label(it.gateIdx) }} " +
                "are wired to the same signal ($sig). Only one output may drive a wire.",
            pin(w.outs[0])
        )
    }
    noLoad.forEach { w ->
        issues += GraphIssue(
            IssueKind.CONTENTION_NO_LOAD, w.outs.map { nodeId(it.gateIdx) },
            "The outputs of ${w.outs.joinToString(" and ") { label(it.gateIdx) }} are wired directly " +
                "together, with no gate input on that wire.",
            pin(w.outs[0])
        )
    }
    val driversPerPin = HashMap<Pair<Int, Int>, Int>()
    (inputWires + nets).forEach { w -> w.ins.forEach { a -> driversPerPin.merge(a.gateIdx to a.pin, 1, Int::plus) } }
    val usedOutputs = (nets + outputWires + noLoad).flatMap { w -> w.outs.map { it.gateIdx } }.toSet()
    gates.forEachIndexed { gi, (m, g) ->
        for (p in 0 until g.inputs) {
            val n = driversPerPin[gi to p] ?: 0
            val at = pinPoint(m, g, Side.INPUT, p)
            if (n == 0) issues += GraphIssue(
                IssueKind.UNWIRED_INPUT, listOf(nodeId(gi)),
                "${inLabel(gi, p)} has no wire. It will be exported unconnected.", at
            )
            else if (n > 1) issues += GraphIssue(
                IssueKind.MULTIPLE_DRIVERS, listOf(nodeId(gi)),
                "${inLabel(gi, p)} is reached by $n separate wires.", at
            )
        }
        if (gi !in usedOutputs) issues += GraphIssue(
            IssueKind.UNWIRED_OUTPUT, listOf(nodeId(gi)),
            "The output of ${label(gi)} has no wire. It will be exported without an output port.",
            pinPoint(m, g, Side.OUTPUT, 0)
        )
    }
    // The pieces of every wire with its signal, for the overlay. A net that also feeds a circuit output is drawn once,
    // as its signal; only wires that are purely a circuit input or output are drawn in the port colour.
    val traces = ArrayList<WireTrace>()
    sortedInputs.forEachIndexed { i, w -> traces += WireTrace(inPorts[i].name, ConnectionKind.INPUT_PORT, w.group) }
    sortedOutputs.forEachIndexed { i, w -> if (w !in nets) traces += WireTrace(netName(w), ConnectionKind.OUTPUT_PORT, w.group) }
    nets.forEach { w ->
        traces += WireTrace(netName(w), if (w.outs.size > 1) ConnectionKind.CONFLICT else ConnectionKind.GATE_TO_GATE, w.group)
    }
    noLoad.forEach { w -> traces += WireTrace("contention", ConnectionKind.CONFLICT, w.group) }
    return CircuitGraph(nodes, inPorts + outPorts, edges, issues, traces)
}

// ---------------------------------------------------------------------------
// Circuit Graph IR v1 serialisation. Hand-written (no org.json) so the key order and
// formatting are deterministic on every platform and the output is unit-testable.
// Root fields: irVersion, entityName, ports, nodes, edges. irVersion is mandatory and always the integer 1 (SRS P8J-IF-01).
// ---------------------------------------------------------------------------

private fun jsonString(s: String): String {
    val sb = StringBuilder("\"")
    for (c in s) when {
        c == '"' -> sb.append("\\\"")
        c == '\\' -> sb.append("\\\\")
        c == '\n' -> sb.append("\\n")
        c == '\r' -> sb.append("\\r")
        c == '\t' -> sb.append("\\t")
        c < ' ' -> sb.append(String.format("\\u%04x", c.code))
        else -> sb.append(c)
    }
    return sb.append('"').toString()
}

private fun jsonObjects(items: List<List<Pair<String, Any>>>): String {
    if (items.isEmpty()) return "[]"
    return items.joinToString(",\n", "[\n", "\n  ]") { fields ->
        fields.joinToString(",\n", "    {\n", "\n    }") { (k, v) ->
            "      ${jsonString(k)}: " + if (v is String) jsonString(v) else v.toString()
        }
    }
}

/** The Circuit Graph IR format version this app writes (SRS P8J-IF-01, P8J-STD-03). */
const val IR_VERSION = 1

fun toIrJson(graph: CircuitGraph, entityName: String): String {
    val ports = graph.ports.map { listOf("name" to it.name, "direction" to it.direction.name, "width" to 1) }
    val nodes = graph.nodes.map { listOf("id" to it.id, "type" to it.gate.name) }
    val edges = graph.edges.map {
        listOf(
            "id" to it.id, "sourceNodeId" to it.sourceNodeId, "sourcePort" to it.sourcePort,
            "targetNodeId" to it.targetNodeId, "targetPort" to it.targetPort, "signalName" to it.signalName
        )
    }
    return "{\n" +
        "  \"irVersion\": $IR_VERSION,\n" +
        "  \"entityName\": ${jsonString(entityName)},\n" +
        "  \"ports\": ${jsonObjects(ports)},\n" +
        "  \"nodes\": ${jsonObjects(nodes)},\n" +
        "  \"edges\": ${jsonObjects(edges)}\n" +
        "}\n"
}
