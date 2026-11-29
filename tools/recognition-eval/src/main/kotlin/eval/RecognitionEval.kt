package eval

import com.arucogate.CircuitGraph
import com.arucogate.CircuitScanner
import com.arucogate.Gate
import com.arucogate.Marker
import com.arucogate.checkDetection
import com.arucogate.extractCircuit
import com.arucogate.graphProblem
import com.arucogate.sideLength
import nu.pattern.OpenCV
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Runs the app's detection pipeline (CircuitScanner -> extractCircuit -> checkDetection/graphProblem)
 * on every labelled image and reports measured accuracy. Usage: <report.md> <datasetDir>...
 * A dataset dir holds <name>.png|jpg + <name>.expected.json (format: generate_synthetic.py).
 */
fun main(args: Array<String>) {
    require(args.size >= 2) { "usage: <report.md> <datasetDir>..." }
    // The evaluator must run with P8B absent (ECO-StR6.1 / P8J-FR-03): no p8b-core class may be on the class path.
    check(runCatching { Class.forName("com.example.p8b_vhdl_backend.VhdlGenerator") }.isFailure) { "P8B is on the class path; this tool must not depend on it" }
    OpenCV.loadLocally()
    val results = args.drop(1).map(::File).filter { it.isDirectory }
        .flatMap { d -> d.listFiles { f -> f.name.endsWith(".expected.json") }!!.sortedBy { it.name }.map { evaluate(it) } }
    val report = Report(results).markdown()
    // The IR text of every scene that produced one, for inspection (next to the report). Files are overwritten, nothing is deleted.
    val irDir = File(File(args[0]).absoluteFile.parentFile, "ir").apply { mkdirs() }
    results.forEach { r -> r.ir.ir?.let { File(irDir, "${r.name}.json").writeText(it, Charsets.UTF_8) } }
    File(args[0]).apply { parentFile?.mkdirs(); writeText(report) }
    println(report)
}

data class Result(
    val name: String, val category: String, val synthetic: Boolean,
    val expMarkers: Int, val detMarkers: Int, val markerTp: Int,
    val posMatched: Int, val typeCorrect: Int, val maxAngleErr: Double, val minSidePx: Double,
    val expConn: Set<String>, val gotConn: Set<String>,
    val expIssues: List<String>, val gotIssues: List<String>,
    val graphExact: Boolean, val problem: String?, val ms: Double, val segments: Int,
    /** Smallest distance between an OUT port's free end and an IN port's free end, in marker sides. */
    val minPortGapSides: Double?,
    /** Image pixels -> IR JSON check, no P8B (IrPipelineCheck.kt). */
    val ir: IrOutcome
)

@Suppress("UNCHECKED_CAST")
fun evaluate(expectedFile: File): Result {
    val exp = MiniJson.parse(expectedFile.readText()) as Map<String, Any?>
    val image = File(expectedFile.parentFile, exp["image"] as String)
    var gray = Imgcodecs.imread(image.path, Imgcodecs.IMREAD_GRAYSCALE)
    require(!gray.empty()) { "cannot read $image" }
    // Same bound as the app (MainActivity.takeStill): long side <= 2048 px.
    val k = minOf(1.0, 2048.0 / max(gray.cols(), gray.rows()))
    if (k < 1.0) { val r = Mat(); Imgproc.resize(gray, r, Size(gray.cols() * k, gray.rows() * k), 0.0, 0.0, Imgproc.INTER_LINEAR); gray = r }

    val t0 = System.nanoTime()
    val frame = CircuitScanner().scan(gray)
    val graph = extractCircuit(frame)
    val problem = checkDetection(frame) ?: graphProblem(graph)
    val ms = (System.nanoTime() - t0) / 1e6

    // ---- markers: match expected to detected by centre distance (< half a side) ----
    val expMarkers = (exp["markers"] as List<Map<String, Any?>>).map {
        ExpMarker((it["id"] as Number).toInt(), (it["cx"] as Number).toDouble() * k, (it["cy"] as Number).toDouble() * k,
            (it["angle"] as Number).toDouble(), (it["side"] as Number).toDouble() * k)
    }
    val used = HashSet<Int>()
    var tp = 0; var pos = 0; var typeOk = 0; var maxErr = 0.0
    for (e in expMarkers) {
        val j = frame.markers.indices.filter { it !in used }.minByOrNull { centreDist(frame.markers[it], e) } ?: continue
        if (centreDist(frame.markers[j], e) > e.side / 2) continue
        used += j; pos++
        val m = frame.markers[j]
        if (m.id == e.id) tp++
        if (Gate.fromMarkerId(m.id)?.name == Gate.fromMarkerId(e.id)?.name) typeOk++
        maxErr = max(maxErr, angleErr(angleOf(m), e.angle))
    }
    val g = exp["graph"] as Map<String, Any?>
    val expConn = canonExpected(g)
    val gotConn = canon(graph)
    val expIssues = (g["issues"] as List<List<Any?>>).map { "${it[0]}:${it[1]}" }.sorted()
    val gotIssues = graph.issues.map { "${it.kind}:${it.nodeIds.sorted().joinToString(",")}" }.sorted()
    val expNodes = (g["nodes"] as List<String>)
    val exact = expNodes == graph.nodes.map { it.gate.name } && expConn == gotConn && expIssues == gotIssues
    val side = frame.markers.map { it.sideLength().toDouble() }.sorted().let { if (it.isEmpty()) 1.0 else it[it.size / 2] }
    val ins = graph.ports.filter { it.direction.name == "IN" }
    val outs = graph.ports.filter { it.direction.name == "OUT" }
    val gap = outs.flatMap { o -> ins.map { i -> hypot((o.freeEnd.x - i.freeEnd.x).toDouble(), (o.freeEnd.y - i.freeEnd.y).toDouble()) / side } }.minOrNull()
    return Result(
        expectedFile.name.removeSuffix(".expected.json"), exp["category"] as String, exp["synthetic"] == true,
        expMarkers.size, frame.markers.size, tp, pos, typeOk, maxErr,
        frame.markers.minOfOrNull { it.sideLength().toDouble() } ?: 0.0,
        expConn, gotConn, expIssues, gotIssues, exact, problem?.message, ms, frame.segments.size, gap,
        checkIr(expectedFile.name.removeSuffix(".expected.json"), graph, problem, g)
    )
}

data class ExpMarker(val id: Int, val cx: Double, val cy: Double, val angle: Double, val side: Double)

fun centreDist(m: Marker, e: ExpMarker): Double {
    val cx = (0..3).sumOf { m.corners[it * 2].toDouble() } / 4
    val cy = (0..3).sumOf { m.corners[it * 2 + 1].toDouble() } / 4
    return hypot(cx - e.cx, cy - e.cy)
}

fun angleOf(m: Marker) = Math.toDegrees(atan2((m.corners[3] - m.corners[1]).toDouble(), (m.corners[2] - m.corners[0]).toDouble()))
fun angleErr(a: Double, b: Double): Double { val d = ((a - b) % 360 + 540) % 360 - 180; return abs(d) }

/** Canonical connection set: links, input-port pin sets, output terminals (port names ignored). */
fun canon(graph: CircuitGraph): Set<String> {
    val out = HashSet<String>()
    graph.edges.filter { !it.sourceNodeId.startsWith("PORT:") && !it.targetNodeId.startsWith("PORT:") }
        .forEach { out += "L:${it.sourceNodeId}.Z>${it.targetNodeId}.${it.targetPort}" }
    graph.edges.filter { it.sourceNodeId.startsWith("PORT:") }.groupBy { it.sourceNodeId }
        .values.forEach { es -> out += "I:" + es.map { "${it.targetNodeId}.${it.targetPort}" }.sorted().joinToString("+") }
    graph.edges.filter { it.targetNodeId.startsWith("PORT:") }.forEach { out += "O:${it.sourceNodeId}.Z" }
    return out
}

@Suppress("UNCHECKED_CAST")
fun canonExpected(g: Map<String, Any?>): Set<String> {
    val out = HashSet<String>()
    (g["links"] as List<List<Any?>>).forEach { out += "L:${it[0]}.Z>${it[2]}.${it[3]}" }
    (g["inputs"] as List<List<List<Any?>>>).forEach { pins -> out += "I:" + pins.map { "${it[0]}.${it[1]}" }.sorted().joinToString("+") }
    (g["outputs"] as List<List<Any?>>).forEach { out += "O:${it[0]}.Z" }
    return out
}

class Report(private val rs: List<Result>) {
    private fun pct(n: Int, d: Int) = if (d == 0) "n/a" else "%.1f %% (%d/%d)".format(100.0 * n / d, n, d)

    fun markdown(): String = buildString {
        appendLine("# P8A recognition evaluation")
        appendLine()
        appendLine("Pipeline: CircuitScanner (DICT_4X4_50) -> detectSegments/relevantSegments -> extractCircuit -> checkDetection/graphProblem,")
        appendLine("compiled from app/src/main/java and run with desktop OpenCV (org.openpnp:opencv 4.9.0-0; the app uses OpenCV 4.14 for Android).")
        val synth = rs.count { it.synthetic }
        appendLine()
        appendLine("Images: ${rs.size} (${synth} synthetic, ${rs.size - synth} real). " +
            if (rs.size == synth) "**All images are synthetic: these figures do not measure real-photo accuracy (SRS FR-02/FR-03 remain unverified on real photographs).**" else "")
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| Metric | Value |")
        appendLine("|---|---|")
        appendLine("| Marker detection recall (correct ID at expected position) | ${pct(rs.sumOf { it.markerTp }, rs.sumOf { it.expMarkers })} |")
        appendLine("| Marker detection precision | ${pct(rs.sumOf { it.markerTp }, rs.sumOf { it.detMarkers })} |")
        appendLine("| Gate classification accuracy (of position-matched markers) | ${pct(rs.sumOf { it.typeCorrect }, rs.sumOf { it.posMatched })} |")
        appendLine("| Max orientation error | %.2f deg |".format(rs.maxOfOrNull { it.maxAngleErr } ?: 0.0))
        val tpC = rs.sumOf { (it.expConn intersect it.gotConn).size }
        appendLine("| Connection recall | ${pct(tpC, rs.sumOf { it.expConn.size })} |")
        appendLine("| Connection precision | ${pct(tpC, rs.sumOf { it.gotConn.size })} |")
        appendLine("| Issue (unwired / contention) agreement, images | ${pct(rs.count { it.expIssues == it.gotIssues }, rs.size)} |")
        appendLine("| Complete circuit graph exact match, images | ${pct(rs.count { it.graphExact }, rs.size)} |")
        appendLine("| Detection time per image (desktop JVM) | median %.0f ms, max %.0f ms |".format(rs.map { it.ms }.sorted()[rs.size / 2], rs.maxOf { it.ms }))
        appendLine()
        append(irSection(rs))
        appendLine("## Uncertainty indicator: OUT-port / IN-port free-end gap")
        appendLine()
        appendLine("A broken link wire is detected as an output port and an input port whose free ends face each other.")
        appendLine("Smallest OUT/IN free-end gap per image (marker sides), split by whether an expected link was missed:")
        appendLine()
        val broken = rs.filter { r -> (r.expConn - r.gotConn).any { it.startsWith("L:") } }
        val fine = rs - broken.toSet()
        fun fmt(l: List<Result>) = l.mapNotNull { it.minPortGapSides }.sorted().joinToString(", ") { "%.1f".format(it) }.ifEmpty { "-" }
        appendLine("| Images | Gaps (sides) |")
        appendLine("|---|---|")
        appendLine("| Missed at least one link (${broken.size}) | ${fmt(broken)} |")
        appendLine("| No missed link (${fine.size}) | ${fmt(fine)} |")
        appendLine()
        appendLine("## By category")
        appendLine()
        appendLine("| Category | Images | Exact graph | Connection recall |")
        appendLine("|---|---|---|---|")
        rs.groupBy { it.category }.forEach { (c, l) ->
            appendLine("| $c | ${l.size} | ${pct(l.count { it.graphExact }, l.size)} | ${pct(l.sumOf { (it.expConn intersect it.gotConn).size }, l.sumOf { it.expConn.size })} |")
        }
        appendLine()
        appendLine("## Per image")
        appendLine()
        appendLine("| Image | Markers exp/det/ok | Min side px | Segments | Conn exp/got/ok | Exact | Port gap (s) | Problem / issue differences | ms |")
        appendLine("|---|---|---|---|---|---|---|---|---|")
        rs.forEach { r ->
            val ok = (r.expConn intersect r.gotConn).size
            val diff = buildList {
                r.problem?.let { add("problem: $it") }
                (r.expConn - r.gotConn).forEach { add("missing $it") }
                (r.gotConn - r.expConn).forEach { add("extra $it") }
                if (r.expIssues != r.gotIssues) add("issues exp ${r.expIssues} got ${r.gotIssues}")
            }.joinToString("; ").ifEmpty { "-" }
            appendLine("| ${r.name} | ${r.expMarkers}/${r.detMarkers}/${r.markerTp} | %.0f | ${r.segments} | ${r.expConn.size}/${r.gotConn.size}/$ok | ${if (r.graphExact) "yes" else "**no**"} | ${r.minPortGapSides?.let { "%.1f".format(it) } ?: "-"} | $diff | %.0f |".format(r.minSidePx, r.ms))
        }
    }
}

/** Tiny JSON reader (objects, arrays, strings, numbers, booleans, null). */
object MiniJson {
    fun parse(t: String): Any? = P(t).v()
    private class P(val t: String) {
        var i = 0
        fun ws() { while (i < t.length && t[i].isWhitespace()) i++ }
        fun v(): Any? { ws(); return when (t[i]) { '{' -> o(); '[' -> a(); '"' -> s(); 't' -> { i += 4; true }; 'f' -> { i += 5; false }; 'n' -> { i += 4; null }; else -> n() } }
        fun n(): Number { val st = i; while (i < t.length && (t[i].isDigit() || t[i] in "+-.eE")) i++; val x = t.substring(st, i); return x.toLongOrNull() ?: x.toDouble() }
        fun s(): String { i++; val b = StringBuilder(); while (t[i] != '"') { if (t[i] == '\\') { i++; b.append(if (t[i] == 'n') '\n' else t[i]) } else b.append(t[i]); i++ }; i++; return b.toString() }
        fun a(): List<Any?> { i++; val r = ArrayList<Any?>(); ws(); if (t[i] == ']') { i++; return r }; while (true) { r += v(); ws(); if (t[i] == ',') i++ else { i++; return r } } }
        fun o(): Map<String, Any?> { i++; val r = LinkedHashMap<String, Any?>(); ws(); if (t[i] == '}') { i++; return r }; while (true) { ws(); val k = s(); ws(); i++; r[k] = v(); ws(); if (t[i] == ',') i++ else { i++; return r } } }
    }
}
