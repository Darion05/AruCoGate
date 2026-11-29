package eval

import com.arucogate.CircuitGraph
import com.arucogate.DetectionProblem
import com.arucogate.assertIrV1
import com.arucogate.toIrJson

/**
 * Image pixels -> IR JSON, checked without P8B (ECO-StR6.1 / P8J-FR-03, TC-P8A-06).
 *
 * The scene was already recognised and its graph built by the app's own code (RecognitionEval.evaluate). Here the SAME graph
 * is serialised with the app's own `toIrJson`, and the resulting JSON text is then
 *   1. checked against Circuit Graph IR v1 with P8A's own checker `assertIrV1` (app/src/test/.../TestBoard.kt, compiled in by
 *      path, see build.gradle.kts), and
 *   2. read back as JSON and compared with the reference circuit of the scene: gate types, gate input pins and connectivity.
 * Step 2 reads the parsed JSON, not the in-memory graph, so a serialiser that dropped or changed an edge is caught.
 * A structurally valid IR that describes the wrong circuit fails step 2: structure alone is not proof of recognition.
 *
 * Nothing here uses P8B: no p8b-core class is on this tool's class path (main() checks that at start-up).
 *
 * Which scenes apply is decided from the scene's REFERENCE (ground truth), never from what the detector returned:
 *  - the reference circuit is exportable  -> the app must produce an IR and it must match the reference (otherwise a failure);
 *  - the reference has a blocking issue (CONTENTION_NO_LOAD: "not expressible in IR v1", CircuitGraph.kt) -> the app must
 *    block the export; no IR is produced, so this is reported separately and is not counted as an IR comparison.
 */
data class IrOutcome(
    /** The reference circuit is exportable, so an IR is expected. */
    val applicable: Boolean,
    /** Why a scene is excluded from the IR comparison (null when applicable). */
    val exclusion: String?,
    /** An IR text was produced (the app did not block the export). */
    val produced: Boolean,
    val structureOk: Boolean,
    val matchesReference: Boolean,
    /** For an excluded (blocking) scene: the app did block the export. */
    val blockedAsExpected: Boolean?,
    val details: List<String>,
    val ir: String?
) {
    val passed: Boolean get() = applicable && produced && structureOk && matchesReference
}

private val BLOCKING_KINDS = setOf("CONTENTION_NO_LOAD")

@Suppress("UNCHECKED_CAST")
fun checkIr(sceneName: String, graph: CircuitGraph, problem: DetectionProblem?, expGraph: Map<String, Any?>): IrOutcome {
    val expIssues = (expGraph["issues"] as List<List<Any?>>).map { it[0].toString() }
    val expNodes = expGraph["nodes"] as List<String>
    val blockedByReference = expIssues.any { it in BLOCKING_KINDS } || expNodes.isEmpty()
    if (blockedByReference) {
        return IrOutcome(
            applicable = false, exclusion = "reference has a blocking issue (${expIssues.filter { it in BLOCKING_KINDS }.ifEmpty { listOf("no gates") }.joinToString()}); export must be blocked",
            produced = false, structureOk = false, matchesReference = false,
            blockedAsExpected = problem != null, details = emptyList(), ir = null
        )
    }
    if (problem != null) {
        return IrOutcome(
            applicable = true, exclusion = null, produced = false, structureOk = false, matchesReference = false,
            blockedAsExpected = null, details = listOf("export blocked although the reference is exportable: ${problem.message}"), ir = null
        )
    }
    val ir = toIrJson(graph, "eval_${sceneName.replace(Regex("[^a-z0-9_]"), "_")}")
    val root = try {
        assertIrV1(ir)
    } catch (e: Throwable) {
        return IrOutcome(true, null, true, false, false, null, listOf("IR v1 structure check failed: ${e.message}"), ir)
    }
    val details = ArrayList<String>()
    val gotNodes = (root["nodes"] as List<Map<String, Any?>>).map { it["type"] as String }
    if (gotNodes != expNodes) details += "gate types: expected $expNodes, IR has $gotNodes"
    val gotConn = canonIr(root)
    val expConn = canonExpected(expGraph)
    (expConn - gotConn).sorted().forEach { details += "missing in IR: $it" }
    (gotConn - expConn).sorted().forEach { details += "extra in IR: $it" }
    return IrOutcome(true, null, true, true, details.isEmpty(), null, details, ir)
}

/** The same canonical L:/I:/O: connection set as [canon], but built from the parsed IR JSON (node ids, pin letters, no port names). */
@Suppress("UNCHECKED_CAST")
fun canonIr(root: Map<String, Any?>): Set<String> {
    val edges = root["edges"] as List<Map<String, Any?>>
    val out = HashSet<String>()
    fun src(e: Map<String, Any?>) = e["sourceNodeId"] as String
    fun dst(e: Map<String, Any?>) = e["targetNodeId"] as String
    edges.filter { !src(it).startsWith("PORT:") && !dst(it).startsWith("PORT:") }
        .forEach { out += "L:${src(it)}.Z>${dst(it)}.${it["targetPort"]}" }
    edges.filter { src(it).startsWith("PORT:") }.groupBy { src(it) }
        .values.forEach { es -> out += "I:" + es.map { "${dst(it)}.${it["targetPort"]}" }.sorted().joinToString("+") }
    edges.filter { dst(it).startsWith("PORT:") }.forEach { out += "O:${src(it)}.Z" }
    return out
}

/** The report section for the IR check. */
fun irSection(rs: List<Result>): String = buildString {
    val applicable = rs.filter { it.ir.applicable }
    val passed = applicable.count { it.ir.passed }
    val excluded = rs.filter { !it.ir.applicable }
    appendLine("## Image pixels -> IR JSON (no P8B)")
    appendLine()
    appendLine("Each scene's recognised graph is serialised with the app's own `toIrJson`; the JSON text is checked with P8A's own IR v1 checker")
    appendLine("(`assertIrV1`) and then compared, from the parsed JSON, with the scene's reference circuit (gate types, gate input pins, connectivity).")
    appendLine("Structural validity alone is not counted as correct. **Synthetic scenes only: this is not real-photo accuracy.**")
    appendLine("No p8b-core class is on this tool's class path (checked at start-up).")
    appendLine()
    appendLine("| Measure | Value |")
    appendLine("|---|---|")
    appendLine("| Scenes whose reference circuit is exportable (IR expected) | ${applicable.size} |")
    appendLine("| IR produced | ${applicable.count { it.ir.produced }} of ${applicable.size} |")
    appendLine("| IR v1 structure check passed | ${applicable.count { it.ir.structureOk }} of ${applicable.size} |")
    appendLine("| IR matches the reference circuit | ${applicable.count { it.ir.matchesReference }} of ${applicable.size} |")
    appendLine("| **Pixels -> IR passed (produced, structure OK, matches reference)** | **$passed of ${applicable.size}** |")
    appendLine("| Excluded: reference has a blocking issue, export must be blocked | ${excluded.size} (blocked as expected: ${excluded.count { it.ir.blockedAsExpected == true }}) |")
    appendLine()
    val failed = applicable.filter { !it.ir.passed }
    if (failed.isNotEmpty()) {
        appendLine("Failures:")
        appendLine()
        failed.forEach { appendLine("- ${it.name}: ${it.ir.details.joinToString("; ").ifEmpty { "not produced" }}") }
        appendLine()
    }
    if (excluded.isNotEmpty()) {
        appendLine("Excluded scenes:")
        appendLine()
        excluded.forEach { appendLine("- ${it.name}: ${it.ir.exclusion}; export blocked by the app: ${if (it.ir.blockedAsExpected == true) "yes" else "**NO**"}") }
        appendLine()
    }
}
