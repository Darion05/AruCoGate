package com.arucogate

/*
 * One colour scheme for the detection overlay, used by the review screen and by the debug dump, so they look the same:
 * circuit inputs blue, circuit outputs orange, contention red, and every signal between gates its own light colour.
 * Colours are ARGB ints. Plain Kotlin, so the scheme is unit-tested on the JVM.
 */
object SignalColors {
    val INPUT: Int = 0xFF64B5F6.toInt()
    val OUTPUT: Int = 0xFFFFB74D.toInt()
    val WARNING: Int = 0xFFFFD54F.toInt()
    val CONFLICT: Int = 0xFFFF0000.toInt()
    val FALLBACK: Int = 0xFF00FFFF.toInt()

    /** Light colours for the signals between gates, in the order the signals appear in the graph. */
    val SIGNALS: List<Int> = listOf(
        0xFF00FFFF, 0xFFFF80AB, 0xFFB2FF59, 0xFFFFFF00, 0xFFB388FF, 0xFF64FFDA, 0xFFFFFFFF, 0xFFFF9E80
    ).map { it.toInt() }

    /** Signal name -> colour for the gate-to-gate signals of [graph]. */
    fun signalColors(graph: CircuitGraph): Map<String, Int> =
        graph.edges.filter { it.kind == ConnectionKind.GATE_TO_GATE }.map { it.signalName }.distinct()
            .withIndex().associate { (i, sig) -> sig to SIGNALS[i % SIGNALS.size] }

    fun of(kind: ConnectionKind, signal: String, signalColors: Map<String, Int>): Int = when (kind) {
        ConnectionKind.GATE_TO_GATE -> signalColors[signal] ?: FALLBACK
        ConnectionKind.INPUT_PORT -> INPUT
        ConnectionKind.OUTPUT_PORT -> OUTPUT
        ConnectionKind.CONFLICT -> CONFLICT
    }

    fun of(wire: WireTrace, signalColors: Map<String, Int>): Int = of(wire.kind, wire.signal, signalColors)
    fun of(edge: GraphEdge, signalColors: Map<String, Int>): Int = of(edge.kind, edge.signalName, signalColors)
}
