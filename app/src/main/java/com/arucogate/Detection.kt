package com.arucogate

// Plain detection data. No Android or OpenCV types here, so it can be unit-tested on the JVM.

data class Marker(val id: Int, val corners: List<Float>) // x0,y0,...,x3,y3 (TL, TR, BR, BL)
data class Segment(val x1: Float, val y1: Float, val x2: Float, val y2: Float)
/** A rectangle in pixels of the upright analysis frame (or of the camera buffer, before it is turned). See OverlayMapping.kt. */
data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isEmpty: Boolean get() = width <= 0f || height <= 0f
}

data class FrameMarkers(
    val markers: List<Marker>,
    val width: Int,
    val height: Int,
    val segments: List<Segment> = emptyList(),
    /** Live preview only: the part of this frame that the on-screen preview shows (see OverlayMapping.kt); null = all of it. */
    val region: Region? = null
)

/** Most gate blocks allowed in one photograph (SRS CC-04 / PR-01). */
const val MAX_GATE_BLOCKS = 8

/** A point in image pixel coordinates. */
data class Pt(val x: Float, val y: Float)

enum class ConnectionKind { GATE_TO_GATE, INPUT_PORT, OUTPUT_PORT, CONFLICT }

/** Plain-language problem plus the next thing the user should do (SRS P8A-UR-05). */
data class DetectionProblem(val message: String, val nextAction: String)

/**
 * Result of detecting one photo. [graph] is the single source for the review overlay,
 * the counts and warnings shown to the user, and the exported IR.
 */
data class Detection(
    val frame: FrameMarkers,
    val graph: CircuitGraph = CircuitGraph.EMPTY,
    val problem: DetectionProblem? = null
) {
    val nodeCount: Int get() = graph.nodes.size
    val portCount: Int get() = graph.ports.size
    val edgeCount: Int get() = graph.edges.size
}

/** Runs marker detection + connection tracing on a captured still. */
fun interface CircuitDetector {
    fun detect(photo: Photo): Detection
}

/** CC-05 / P8A-FR-11: smallest marker side, in pixels of the image that is analysed. */
const val MIN_MARKER_PX = 40f

/** Checks the rules that make a photo unusable (SRS P8A-FR-04, CC-04). Null = OK. */
fun checkDetection(frame: FrameMarkers): DetectionProblem? {
    if (frame.markers.isEmpty()) {
        return DetectionProblem(
            "No gate blocks were found in the photo.",
            "Check that every block is inside the frame, evenly lit and in focus, then retake the photo."
        )
    }
    val unknown = frame.markers.map { it.id }
        .filter { Gate.fromMarkerId(it) == null }
        .distinct()
        .sorted()
    if (unknown.isNotEmpty()) {
        val msg = if (unknown.size == 1) "Marker ID ${unknown[0]} is not an approved gate block."
        else "Marker IDs ${unknown.joinToString(", ")} are not approved gate blocks."
        return DetectionProblem(
            msg,
            "Remove or replace the block(s) outlined in red, then retake the photo."
        )
    }
    val gates = frame.markers.size
    if (gates > MAX_GATE_BLOCKS) {
        return DetectionProblem(
            "Found $gates gate blocks, but the limit is $MAX_GATE_BLOCKS.",
            "Remove blocks until there are $MAX_GATE_BLOCKS or fewer, then retake the photo."
        )
    }
    val smallest = frame.markers.minOf { it.sideLength() }
    if (smallest < MIN_MARKER_PX) {
        return DetectionProblem(
            "The gate markers are too small: the smallest is about ${smallest.toInt()} pixels wide, and ${MIN_MARKER_PX.toInt()} are needed.",
            "Move closer so that every marker is at least ${MIN_MARKER_PX.toInt()} pixels wide, then retake the photo."
        )
    }
    return null
}

/** Turns a graph problem that cannot be exported (see [CircuitGraph.blockingIssues]) into a retake prompt. */
fun graphProblem(graph: CircuitGraph): DetectionProblem? {
    val issue = graph.blockingIssues.firstOrNull() ?: return null
    return DetectionProblem(
        issue.message,
        "Separate the wires so that each gate output drives its own wire, then retake the photo."
    )
}
