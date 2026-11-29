package com.arucogate

/**
 * The single, validated representation of a scanned circuit.
 *
 * Built once per photo by [extractCircuit] (Netlist.kt). Everything downstream reads
 * this same object, so what the user reviews is exactly what is exported:
 *  - the review overlay draws [edges], [ports] and [issues];
 *  - the review/export screens show its counts and warnings;
 *  - [toIrJson] serialises it to Circuit Graph IR v1 for P8B.
 *
 * No ports are invented: a primary port exists only where a detected wire has a free end.
 * Missing or conflicting connections are kept as [issues] (and, for contention, as edges)
 * instead of being hidden.
 */
data class CircuitGraph(
    val nodes: List<GraphNode>,
    val ports: List<GraphPort>,
    val edges: List<GraphEdge>,
    val issues: List<GraphIssue>,
    /** The detected wire pieces of each wire, with its signal, for drawing the wires in their signal's colour. Not part of the IR. */
    val wires: List<WireTrace> = emptyList()
) {
    /** Problems that make the circuit impossible to express in the IR; approval is blocked. */
    val blockingIssues: List<GraphIssue> get() = issues.filter { it.blocking }

    /** Problems that are exported as-is (P8B will report them); approval needs acknowledgement. */
    val warnings: List<GraphIssue> get() = issues.filter { !it.blocking }

    companion object {
        val EMPTY = CircuitGraph(emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/**
 * The detected pieces of one physical wire. [signal] is the name of what it carries: an input or output port name
 * (`in_a`, `out_z`), a gate-to-gate signal (`sig_1`), or `contention` for outputs wired together with no load.
 * [kind] says which colour family it belongs to. Used only to draw the overlay.
 */
data class WireTrace(val signal: String, val kind: ConnectionKind, val segments: List<Segment>)

/** One recognised gate. [id] is `node_<n>`, numbered from 1 left to right in the circuit's own frame (see gatesLeftToRight), whichever way the board is turned in the photo. */
data class GraphNode(val id: String, val gate: Gate, val marker: Marker)

enum class PortDirection { IN, OUT }

/** A primary port: a detected wire with one end attached to gate pin(s) and one free end. */
data class GraphPort(val name: String, val direction: PortDirection, val freeEnd: Pt)

/**
 * One IR edge (source terminal -> target terminal) plus its overlay geometry.
 * Node IDs are `node_<n>` or `PORT:<name>`; ports are `Z`/`A`/`B` on gates, `out`/`in` on ports.
 */
data class GraphEdge(
    val id: String,
    val sourceNodeId: String,
    val sourcePort: String,
    val targetNodeId: String,
    val targetPort: String,
    val signalName: String,
    val from: Pt,
    val to: Pt,
    val kind: ConnectionKind
)

enum class IssueKind {
    /** One wire touches two or more gate outputs and at least one gate input. Exported. */
    CONTENTION,

    /** One wire joins two or more gate outputs and nothing else. Not expressible in IR v1. */
    CONTENTION_NO_LOAD,

    /** A gate input is reached by more than one separate wire. Exported. */
    MULTIPLE_DRIVERS,

    /** A gate input has no detected wire. Exported unconnected (floating). */
    UNWIRED_INPUT,

    /** A gate output has no detected wire. Exported without an output port. */
    UNWIRED_OUTPUT
}

/**
 * A missing or conflicting connection, in plain language, located at [at] (image pixels)
 * so the overlay can mark it.
 */
data class GraphIssue(
    val kind: IssueKind,
    val nodeIds: List<String>,
    val message: String,
    val at: Pt
) {
    val blocking: Boolean get() = kind == IssueKind.CONTENTION_NO_LOAD
}

/** "node_3" -> 3: the number shown on the review screen, the same left-to-right numbering as the IR. */
fun gateNumber(nodeId: String): Int? = nodeId.removePrefix("node_").toIntOrNull()

/**
 * The connections as plain text for the review screen, one line per edge in the order they are exported, e.g.
 * "in_a → 1 NOR, pin A", "1 NOR → 2 AND, pin A", "3 NOT → out_z". Same data as the overlay and the IR.
 */
fun CircuitGraph.connectionLines(): List<String> {
    val gates = nodes.associate { it.id to "${gateNumber(it.id) ?: "?"} ${it.gate.name}" }
    fun end(id: String) = if (id.startsWith("PORT:")) id.removePrefix("PORT:") else gates[id] ?: id
    return edges.map { e ->
        val pin = if (e.targetNodeId.startsWith("PORT:")) "" else ", pin ${e.targetPort}"
        "${end(e.sourceNodeId)} → ${end(e.targetNodeId)}$pin"
    }
}
