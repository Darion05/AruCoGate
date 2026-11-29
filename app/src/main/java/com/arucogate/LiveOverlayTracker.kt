package com.arucogate

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Live preview only: stops the cyan wire pieces and the green marker outlines from flickering in and out.
 *
 * The detector runs on every camera frame from scratch, and each stage ends in a hard cutoff (the Hough vote count,
 * the "darker than the paper on both sides" test, the reach filter). Sensor noise and hand shake push a borderline
 * piece over a cutoff on one frame and back under it on the next, so it blinks. This class adds hysteresis, the way a
 * Schmitt trigger or a switch debouncer does: a different condition to switch ON than to switch OFF, plus a hold time.
 *   - A wire piece is shown once it has been found in [SHOW_HITS] of the last 3 frames (not on a single sighting).
 *   - Once shown, it stays for [segmentHoldMs] after it was last found, so a missed frame or two does not hide it.
 *   - Its end points are smoothed ([SMOOTHING]), so a piece does not shimmer by a pixel or two.
 *   - A marker that is not found keeps its last outline for [markerHoldMs]. Each marker is held separately, not only
 *     when every marker is lost.
 *
 * It does NOT change what the detector finds, and the captured still, the graph and the exported IR never pass through
 * it (CLAUDE.md: the live view is only a framing hint). Plain Kotlin, no Android or OpenCV types, so it is unit-tested
 * on the JVM. Not thread-safe: use one instance from one analysis thread.
 */
class LiveOverlayTracker(
    private val markerHoldMs: Long = 300L,
    private val segmentHoldMs: Long = 300L
) {
    private class MarkerTrack(var marker: Marker, var lastSeenMs: Long)

    private class SegmentTrack(
        var x1: Float, var y1: Float, var x2: Float, var y2: Float,
        var lastSeenMs: Long,
        var recent: Int,          // last 3 frames, newest in bit 0: 1 = found in that frame
        var shown: Boolean = false
    )

    private val markerTracks = ArrayList<MarkerTrack>()
    private val segmentTracks = ArrayList<SegmentTrack>()
    private var lastSide = 0f

    // How far the markers moved since the last frame (median over the markers found again). The wire pieces are
    // moved by the same amount before they are matched, so a quick pan does not make every piece look new.
    private var moveX = 0f
    private var moveY = 0f

    /** Forgets every held marker and wire piece: used when the picture is turned (rotation changed), so nothing is held in the old orientation. */
    fun reset() {
        markerTracks.clear(); segmentTracks.clear(); moveX = 0f; moveY = 0f
    }

    /**
     * The markers to show: every marker found this frame, plus each marker found within the last [markerHoldMs]
     * that is not found now. A marker is matched to its track by ID AND position, because an ID only names the gate
     * type (two AND gates both have ID 0).
     */
    fun markers(detected: List<Marker>, nowMs: Long): List<Marker> {
        val unmatched = markerTracks.toMutableList()
        val next = ArrayList<MarkerTrack>()
        val dxs = ArrayList<Float>()
        val dys = ArrayList<Float>()
        for (m in detected) {
            val side = side(m)
            val c = center(m)
            val t = unmatched
                .filter { it.marker.id == m.id && dist(center(it.marker), c) <= MATCH_SIDES * side }
                .minByOrNull { dist(center(it.marker), c) }
            if (t != null) {
                val before = center(t.marker)
                dxs += c.first - before.first; dys += c.second - before.second
                unmatched.remove(t); t.marker = m; t.lastSeenMs = nowMs; next += t
            } else {
                next += MarkerTrack(m, nowMs)
            }
        }
        for (t in unmatched) {
            if (nowMs - t.lastSeenMs > markerHoldMs) continue
            // Not held if a marker found now has replaced it: one right on top of it with any ID (the ID was misread
            // on one of the frames), or one of the same ID that has moved a little (the camera moved). Otherwise a
            // second, ghost outline would be drawn beside the real one.
            val side = side(t.marker)
            val c = center(t.marker)
            val replaced = detected.any {
                val d = dist(center(it), c)
                d <= OVERLAP_SIDES * side || (it.id == t.marker.id && d <= MOVED_SIDES * side)
            }
            if (!replaced) next += t
        }
        markerTracks.clear(); markerTracks.addAll(next)
        moveX = median(dxs); moveY = median(dys)
        return next.map { it.marker }
    }

    /**
     * The wire pieces to show, from this frame's detected [segments]. [markers] are the markers used by this frame's
     * detection (after [markers]); their median side is the length unit for every tolerance, so it works at any
     * camera distance.
     */
    fun segments(segments: List<Segment>, markers: List<Marker>, nowMs: Long): List<Segment> {
        if (markers.isNotEmpty()) lastSide = markers.map { side(it) }.sorted()[markers.size / 2]
        val s = lastSide

        // Follow the camera: move every track by how far the markers moved (rotation and zoom are not corrected).
        if (moveX != 0f || moveY != 0f) {
            for (t in segmentTracks) { t.x1 += moveX; t.x2 += moveX; t.y1 += moveY; t.y2 += moveY }
        }
        moveX = 0f; moveY = 0f

        val seenNow = HashSet<SegmentTrack>()
        if (s > 0f) {
            // Longest first, so a long piece claims its track before a short piece of the same wire can.
            for (seg in segments.sortedByDescending { length(it) }) {
                val t = segmentTracks
                    .filter { matches(it, seg, s) }
                    .minByOrNull { offset(it, seg) }
                if (t == null) {
                    segmentTracks += SegmentTrack(seg.x1, seg.y1, seg.x2, seg.y2, nowMs, recent = 0).also { seenNow += it }
                } else if (seenNow.add(t)) {
                    blend(t, seg)
                    t.lastSeenMs = nowMs
                }
                // else: another piece already claimed this track this frame; it is the same wire, so it adds nothing.
            }
        }

        val tracks = segmentTracks.iterator()
        while (tracks.hasNext()) {
            val t = tracks.next()
            t.recent = ((t.recent shl 1) or (if (t in seenNow) 1 else 0)) and 0b111
            if (!t.shown && Integer.bitCount(t.recent) >= SHOW_HITS) t.shown = true
            val gone = if (t.shown) nowMs - t.lastSeenMs > segmentHoldMs else t.recent == 0
            if (gone) tracks.remove()
        }
        return segmentTracks.filter { it.shown }.map { Segment(it.x1, it.y1, it.x2, it.y2) }
    }

    // --- matching -----------------------------------------------------------------------------------------------

    /** Same wire: nearly parallel, ends close to the track's line, and overlapping or nearly touching along it. */
    private fun matches(t: SegmentTrack, seg: Segment, s: Float): Boolean {
        val tl = hypot(t.x2 - t.x1, t.y2 - t.y1)
        val sl = length(seg)
        if (tl == 0f || sl == 0f) return false
        val ux = (t.x2 - t.x1) / tl
        val uy = (t.y2 - t.y1) / tl
        // |sin| of the angle between them (direction does not matter, so reversed end points are fine)
        val cross = abs(ux * (seg.y2 - seg.y1) - uy * (seg.x2 - seg.x1)) / sl
        if (cross > MAX_SIN_ANGLE) return false
        val tol = SEG_TOL_SIDES * s
        if (perp(t, seg.x1, seg.y1) > tol || perp(t, seg.x2, seg.y2) > tol) return false
        val a = (seg.x1 - t.x1) * ux + (seg.y1 - t.y1) * uy
        val b = (seg.x2 - t.x1) * ux + (seg.y2 - t.y1) * uy
        val gap = max(0f, max(min(a, b) - tl, 0f - max(a, b)))
        return gap <= tol
    }

    private fun perp(t: SegmentTrack, x: Float, y: Float): Float {
        val tl = hypot(t.x2 - t.x1, t.y2 - t.y1)
        return abs((t.x2 - t.x1) * (y - t.y1) - (t.y2 - t.y1) * (x - t.x1)) / tl
    }

    private fun offset(t: SegmentTrack, seg: Segment) = perp(t, seg.x1, seg.y1) + perp(t, seg.x2, seg.y2)

    /** Moves the track's two ends toward the new piece's ends, pairing each end with the one nearest along the line. */
    private fun blend(t: SegmentTrack, seg: Segment) {
        val tl = hypot(t.x2 - t.x1, t.y2 - t.y1)
        val ux = (t.x2 - t.x1) / tl
        val uy = (t.y2 - t.y1) / tl
        val a = (seg.x1 - t.x1) * ux + (seg.y1 - t.y1) * uy
        val b = (seg.x2 - t.x1) * ux + (seg.y2 - t.y1) * uy
        val (sx, sy, ex, ey) = if (a <= b) listOf(seg.x1, seg.y1, seg.x2, seg.y2) else listOf(seg.x2, seg.y2, seg.x1, seg.y1)
        t.x1 += SMOOTHING * (sx - t.x1); t.y1 += SMOOTHING * (sy - t.y1)
        t.x2 += SMOOTHING * (ex - t.x2); t.y2 += SMOOTHING * (ey - t.y2)
    }

    // --- small geometry helpers (own copies, so this file needs only Detection.kt) ------------------------------

    private fun length(s: Segment) = hypot(s.x2 - s.x1, s.y2 - s.y1)

    private fun center(m: Marker): Pair<Float, Float> =
        Pair((0..3).sumOf { m.corners[it * 2].toDouble() }.toFloat() / 4f, (0..3).sumOf { m.corners[it * 2 + 1].toDouble() }.toFloat() / 4f)

    private fun side(m: Marker): Float {
        // mean of the four edge lengths
        var sum = 0f
        for (i in 0..3) {
            val j = (i + 1) % 4
            sum += hypot(m.corners[j * 2] - m.corners[i * 2], m.corners[j * 2 + 1] - m.corners[i * 2 + 1])
        }
        return sum / 4f
    }

    private fun dist(a: Pair<Float, Float>, b: Pair<Float, Float>) = hypot(a.first - b.first, a.second - b.second)

    private fun median(v: List<Float>): Float =
        if (v.isEmpty()) 0f else v.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2f }

    companion object {
        /** A piece appears once found in this many of the last 3 frames. */
        const val SHOW_HITS = 2
        /** Weight of the newest measurement when moving a shown piece's ends (1 = no smoothing). */
        const val SMOOTHING = 0.5f
        // All distances are multiples of the marker side (same rule as WireTuning).
        const val SEG_TOL_SIDES = 0.2f    // less than half the 0.6-side gap between the A and B wires into one gate
        const val MAX_SIN_ANGLE = 0.2f    // about 11.5 degrees
        const val MATCH_SIDES = 0.75f     // a marker found within this of its track's centre is the same marker
        const val OVERLAP_SIDES = 0.5f    // a held marker this close to a found one has been replaced by it
        const val MOVED_SIDES = 2.0f      // ... or, with the same ID, has moved this far (camera movement)
    }
}
