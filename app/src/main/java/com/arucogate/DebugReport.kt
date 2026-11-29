package com.arucogate

import java.util.Locale

/*
 * Text of the debug dump (the "Save debug files" button, developer mode only). Plain Kotlin with no Android types,
 * so it is unit-tested on the JVM. The images and files are written by DebugExport.kt.
 *
 * The point of the dump is to tell WHERE a wire is lost:
 *   - a wire with no kept piece in "still segments" was lost by detection (WireDetect);
 *   - a wire that has a kept piece but no entry under "Connections" was lost when the graph was built (Netlist).
 */

private fun fmt(v: Float) = String.format(Locale.US, "%.1f", v)

private fun medianSide(markers: List<Marker>): String =
    if (markers.isEmpty()) "no markers" else fmt(markers.map { it.sideLength() }.sorted()[markers.size / 2]) + " px"

private fun segmentLines(segments: List<Segment>): List<String> =
    if (segments.isEmpty()) listOf("  (none)")
    else segments.mapIndexed { i, s -> "  ${i + 1}: (${fmt(s.x1)}, ${fmt(s.y1)}) -> (${fmt(s.x2)}, ${fmt(s.y2)})" }

/**
 * The full report. [detection] is null if there is no detection yet (the debug button is hidden then, but the
 * builder does not depend on it); [live] is the live frame taken when the shutter was pressed, if there was one.
 */
fun debugReportText(
    stamp: String, stillWidth: Int, stillHeight: Int, detection: Detection?, live: FrameMarkers?,
    liveNotes: List<String> = emptyList(), stillNotes: List<String> = emptyList(), timingText: String? = null
): String {
    val out = ArrayList<String>()
    out += "AruCoGate debug dump $stamp"
    out += ""
    out += "FRAMING: the still is cropped to the region the preview showed (since commit a35f776). The live analysis"
    out += "frame is NOT cropped like that: it is the whole camera frame as CameraX delivers it (its real size and shape"
    out += "are in the live section below; the default is 640x480, and a requested 1280x960 may come back as another"
    out += "shape). They show different areas, and their pixel sizes differ, so marker sizes and coordinates cannot be"
    out += "compared between the two."
    out += ""

    out += "== STILL (the exact picture the detector analysed: still_raw.png) =="
    out += "size: $stillWidth x $stillHeight px"
    stillNotes.forEach { out += it }
    val frame = detection?.frame
    if (frame == null) {
        out += "no detection"
    } else {
        out += "detection frame size: ${frame.width} x ${frame.height} px"
        out += "markers: ${frame.markers.size}, median marker side: ${medianSide(frame.markers)} (the app needs at least ${MIN_MARKER_PX.toInt()} px)"
        frame.markers.sortedBy { it.center().first }.forEach {
            val (cx, cy) = it.center()
            out += "  marker id ${it.id} (${Gate.fromMarkerId(it.id)?.name ?: "not approved"}): centre (${fmt(cx)}, ${fmt(cy)}), side ${fmt(it.sideLength())} px"
        }
        out += "wire pieces kept by WireDetect: ${frame.segments.size} (cyan in still_overlay.png)"
        out += segmentLines(frame.segments)
    }
    detection?.problem?.let {
        out += ""
        out += "PROBLEM SHOWN TO THE USER: ${it.message}"
        out += "NEXT ACTION SHOWN: ${it.nextAction}"
    }
    out += ""

    val graph = detection?.graph
    out += "== GRAPH (what would be exported) =="
    if (graph == null) {
        out += "no graph"
    } else {
        out += "gates: ${graph.nodes.size}, circuit ports: ${graph.ports.size}, connections: ${graph.edges.size}, issues: ${graph.issues.size}"
        out += ""
        out += "Connections (the list on the review screen):"
        val lines = graph.connectionLines()
        out += if (lines.isEmpty()) listOf("  (none)") else lines.mapIndexed { i, l -> "  ${i + 1}: $l" }
        out += ""
        out += "Edges in detail:"
        out += if (graph.edges.isEmpty()) listOf("  (none)") else graph.edges.map {
            "  ${it.id}: ${it.sourceNodeId}.${it.sourcePort} -> ${it.targetNodeId}.${it.targetPort}, signal ${it.signalName}, " +
                "${it.kind}, from (${fmt(it.from.x)}, ${fmt(it.from.y)}) to (${fmt(it.to.x)}, ${fmt(it.to.y)})"
        }
        out += ""
        out += "Circuit ports:"
        out += if (graph.ports.isEmpty()) listOf("  (none)") else graph.ports.map {
            "  ${it.name} (${it.direction}), free end at (${fmt(it.freeEnd.x)}, ${fmt(it.freeEnd.y)})"
        }
        out += ""
        // Every issue, not the first few that the review screen lists.
        out += "ALL issues (the review screen lists only the first few):"
        out += if (graph.issues.isEmpty()) listOf("  (none)") else graph.issues.mapIndexed { i, it ->
            "  ${i + 1}: ${it.kind}${if (it.blocking) " (blocking)" else ""} at (${fmt(it.at.x)}, ${fmt(it.at.y)}): ${it.message}"
        }
    }
    out += ""

    out += "== LIVE FRAME at the moment the shutter was pressed (live_raw.png) =="
    if (live == null) {
        out += "not available (no live frame was analysed before the shutter)"
    } else {
        out += "size: ${live.width} x ${live.height} px"
        liveNotes.forEach { out += it }
        out += "markers: ${live.markers.size}, median marker side: ${medianSide(live.markers)}"
        out += "wire pieces after the live tracker: ${live.segments.size} (cyan in live_overlay.png)"
        out += segmentLines(live.segments)
    }
    return out.joinToString("\n") + "\n" + (timingText?.let { "\n$it" } ?: "")
}
