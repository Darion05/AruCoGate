package com.arucogate

import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

fun detectSegments(upright: Mat, markers: List<Marker>): List<Segment> {
    if (markers.isEmpty()) return emptyList()
    val s = markers.map { it.sideLength() }.sorted()[markers.size / 2]

    val blur = Mat()
    val bin = Mat()
    val edges = Mat()
    val lines = Mat()
    try {
        Imgproc.GaussianBlur(upright, blur, Size(5.0, 5.0), 0.0)
        Imgproc.adaptiveThreshold(
            blur, bin, 255.0,
            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY_INV, 21, 10.0
        )

        // Blank out the markers in the binary image (no false edges this way)
        for (m in markers) {
            val (cx, cy) = m.center()
            val pts = (0..3).map { i ->
                Point(
                    (cx + (m.corners[i * 2] - cx) * 1.3f).toDouble(),
                    (cy + (m.corners[i * 2 + 1] - cy) * 1.3f).toDouble()
                )
            }
            Imgproc.fillConvexPoly(bin, MatOfPoint(*pts.toTypedArray()), Scalar(0.0))
        }

        Imgproc.Canny(bin, edges, 50.0, 150.0)
        Imgproc.HoughLinesP(
            edges, lines, 1.0, Math.PI / 180, 30,
            (WireTuning.MIN_SEGMENT * s).toDouble(),
            (WireTuning.LINK_GAP * s).toDouble()
        )

        val all = ArrayList<Segment>()
        for (i in 0 until lines.rows()) {
            val l = lines.get(i, 0)
            all += Segment(l[0].toFloat(), l[1].toFloat(), l[2].toFloat(), l[3].toFloat())
        }
        val longest = all
            .sortedByDescending { hypot(it.x2 - it.x1, it.y2 - it.y1) }
            .take(300)

        val px = pixelReader(upright)
        val thin = extendAlongInk(px, trimPaperTails(px, keepThinDarkLines(upright, longest, s), s), s)
        val merged = mergeCollinear(thin, s)
        return merged + pinBridges(px, merged, markers, s)
    } finally {
        blur.release(); bin.release(); edges.release(); lines.release()
    }
}

// A real wire is darker than the pixels on BOTH sides of it.
// Screen borders, toolbar edges, etc. are only dark on one side, so they fail.
private fun keepThinDarkLines(gray: Mat, segs: List<Segment>, s: Float): List<Segment> {
    val px = pixelReader(gray)
    return segs.filter { darkLineFraction(px, it, s) >= 0.7f }
}

/** Grey value (0-255) at an image point, or -1 outside the image. */
private fun pixelReader(gray: Mat): (Float, Float) -> Int {
    val w = gray.cols()
    val h = gray.rows()
    val data = ByteArray(w * h)
    gray.get(0, 0, data)
    return { x, y ->
        val xi = x.toInt()
        val yi = y.toInt()
        if (xi < 0 || yi < 0 || xi >= w || yi >= h) -1 else data[yi * w + xi].toInt() and 0xFF
    }
}

/**
 * Share of the points along [seg] that look like a thin dark line: darker than the paper on both sides.
 * Pure (reads pixels through [px]), so it is unit-tested without OpenCV.
 */
internal fun darkLineFraction(px: (Float, Float) -> Int, seg: Segment, s: Float): Float {
    val d = maxOf(4f, 0.04f * s)   // nearest distance to look either side of the line
    val minDrop = 25               // how much darker the wire must be (0-255)
    // The segment found by the line detector lies on an EDGE of the drawn line, not on its centre, and a rotated
    // line's edge is stair-stepped. So first move to the darkest pixel near the segment (the line's centre), then
    // look for lighter paper on both sides at several distances, up to 0.2 marker sides: thick lines (up to about
    // 0.35 marker sides) pass, while a shadow or a block edge, dark on one side only, still fails.
    val search = maxOf(2, (0.06f * s).toInt())
    val sides = listOf(d, 0.1f * s, 0.2f * s).filter { it >= d }.distinct()

    val dx = seg.x2 - seg.x1
    val dy = seg.y2 - seg.y1
    val len = hypot(dx, dy)
    if (len == 0f) return 0f
    val nx = -dy / len
    val ny = dx / len
    val steps = (len / 6f).toInt().coerceAtLeast(4)

    var good = 0
    var total = 0
    for (i in 1 until steps) {
        val t = i / steps.toFloat()
        val x = seg.x1 + dx * t
        val y = seg.y1 + dy * t
        var c = 255
        var k0 = 0
        for (k in -search..search) {            // darkest pixel across the line, near the segment
            val v = px(x + nx * k, y + ny * k)
            if (v in 0 until c) { c = v; k0 = k }
        }
        val cx = x + nx * k0
        val cy = y + ny * k0
        var seen = false
        var ok = false
        for (dist in sides) {
            val a = px(cx + nx * dist, cy + ny * dist)
            val b = px(cx - nx * dist, cy - ny * dist)
            if (a < 0 || b < 0) continue
            seen = true
            if (a - c >= minDrop && b - c >= minDrop) { ok = true; break }
        }
        if (!seen) continue
        total++
        if (ok) good++
    }
    return if (total == 0) 0f else good / total.toFloat()
}

/**
 * Cuts off the end of a detected line that lies across plain paper. The line detector bridges gaps of up to
 * LINK_GAP along a line, so a wire that stops just short of another, perpendicular wire is often extended across
 * the paper onto it (the edge pixels of the other wire line up with it). Two separate wires then look joined: seen
 * as false driver contention where the wire into pin B turns its corner 0.6 sides below the wire into pin A
 * (layout sheets C16, C26, C36). Within the last 0.9 marker sides of each end, a stretch of paper at least 0.15
 * sides long means the line really ended before it: the end moves back to where the ink is. Pure, so unit-tested.
 */
internal fun trimPaperTails(px: (Float, Float) -> Int, segs: List<Segment>, s: Float): List<Segment> {
    val search = maxOf(2, (0.06f * s).toInt())
    val side = 0.2f * s
    val step = maxOf(1.5f, 0.04f * s)
    val maxWindow = 0.9f * s   // a run-on can be up to LINK_GAP plus the other wire's width
    val minGap = 0.15f * s
    return segs.map { seg ->
        val dx = seg.x2 - seg.x1
        val dy = seg.y2 - seg.y1
        val len = hypot(dx, dy)
        val window = minOf(maxWindow, len / 2)   // short pieces too: a short piece spanning the gap would be re-merged
        if (window < 2 * minGap) return@map seg
        val ux = dx / len
        val uy = dy / len
        val nx = -uy
        val ny = ux
        // Paper at distance t along the line: even the darkest pixel across it is about as light as the paper beside it
        fun paper(t: Float): Boolean {
            val x = seg.x1 + ux * t
            val y = seg.y1 + uy * t
            var c = 255
            for (k in -search..search) {
                val v = px(x + nx * k, y + ny * k)
                if (v in 0 until c) c = v
            }
            val ref = maxOf(px(x + nx * side, y + ny * side), px(x - nx * side, y - ny * side))
            return ref >= 0 && ref - c < 25
        }
        // From the end at t = 0 inwards (dir = +1) or from t = len inwards (dir = -1): new end, or null to keep it
        fun cut(from: Float, dir: Int): Float? {
            var t = 0f
            var gapStart = -1f
            while (t <= window) {
                val here = from + dir * t
                if (paper(here)) {
                    if (gapStart < 0) gapStart = t
                } else if (gapStart >= 0) {
                    if (t - gapStart >= minGap) return here     // ink again after a real gap: the line starts here
                    gapStart = -1f
                }
                t += step
            }
            return null
        }
        val a = cut(0f, 1) ?: 0f
        val b = cut(len, -1) ?: len
        if (a == 0f && b == len) seg
        else Segment(seg.x1 + ux * a, seg.y1 + uy * a, seg.x1 + ux * b, seg.y1 + uy * b)
    }
}

/**
 * Lengthens each detected line along its own direction while the pixels ahead are still a thin dark line (the same
 * test as every wire), by at most 3 marker sides. The line detector often finds only part of a straight wire; the
 * missing part can leave a gap wider than LINK_GAP, so the wire falls apart (a gate's own output wire seen as a
 * separate circuit output, or an input left unwired: layout sheets C03 and a tighter C38). The walk stops where the
 * ink stops: at a corner, a crossing, a gap of paper or a marker. Pure, so unit-tested.
 */
internal fun extendAlongInk(px: (Float, Float) -> Int, segs: List<Segment>, s: Float): List<Segment> {
    val search = maxOf(2, (0.06f * s).toInt())
    val d = maxOf(4f, 0.04f * s)
    val sides = listOf(d, 0.1f * s, 0.2f * s).filter { it >= d }.distinct()
    val step = maxOf(1.5f, 0.04f * s)
    val maxExt = 3f * s
    // A point on a thin dark line running along (ux, uy): darker than the paper on both sides of it
    fun ink(x: Float, y: Float, nx: Float, ny: Float): Boolean {
        var c = 255
        var k0 = 0
        for (k in -search..search) {
            val v = px(x + nx * k, y + ny * k)
            if (v in 0 until c) { c = v; k0 = k }
        }
        val cx = x + nx * k0
        val cy = y + ny * k0
        for (dist in sides) {
            val a = px(cx + nx * dist, cy + ny * dist)
            val b = px(cx - nx * dist, cy - ny * dist)
            if (a < 0 || b < 0) return false
            if (a - c >= 25 && b - c >= 25) return true
        }
        return false
    }
    return segs.map { seg ->
        val dx = seg.x2 - seg.x1
        val dy = seg.y2 - seg.y1
        val len = hypot(dx, dy)
        if (len == 0f) return@map seg
        val ux = dx / len
        val uy = dy / len
        val nx = -uy
        val ny = ux
        fun reach(x: Float, y: Float, sx: Float, sy: Float): Float {   // how far the ink goes on from (x, y)
            var t = 0f
            while (t + step <= maxExt && ink(x + sx * (t + step), y + sy * (t + step), nx, ny)) t += step
            return t
        }
        val back = reach(seg.x1, seg.y1, -ux, -uy)
        val ahead = reach(seg.x2, seg.y2, ux, uy)
        if (back == 0f && ahead == 0f) seg
        else Segment(seg.x1 - ux * back, seg.y1 - uy * back, seg.x2 + ux * ahead, seg.y2 + uy * ahead)
    }
}

/**
 * The short piece that joins the A and B branches of one wire (tied inputs, or one output feeding both pins of a
 * gate, SRS 1.3.1.8). Pins A and B are only about 0.6 marker sides apart, so that piece is at the line detector's
 * minimum length and is often missed; the B branch then looks like a separate wire with its own (phantom) input.
 *
 * For each two-input gate, take the detected lines that run into its upper (A) and lower (B) input half side by
 * side, and look at the pixels on the straight path between them, from the gate outwards. If that path is itself a
 * dark line (the same test as every other wire), add it as a segment. Paper between two separate wires adds
 * nothing, so two close but separate wires stay separate. At most one piece per gate. Pure, so unit-tested.
 */
internal fun pinBridges(px: (Float, Float) -> Int, segs: List<Segment>, markers: List<Marker>, s: Float): List<Segment> {
    val out = ArrayList<Segment>()
    for (m in markers) {
        if (Gate.fromMarkerId(m.id)?.inputs != 2) continue
        val side = m.sideLength()
        if (side <= 0f) continue
        val (cx, cy) = m.center()
        val rl = hypot(m.corners[2] - m.corners[0], m.corners[3] - m.corners[1])
        val dl = hypot(m.corners[6] - m.corners[0], m.corners[7] - m.corners[1])
        if (rl == 0f || dl == 0f) continue
        val rx = (m.corners[2] - m.corners[0]) / rl     // marker "right" unit vector
        val ry = (m.corners[3] - m.corners[1]) / rl
        val ux = (m.corners[6] - m.corners[0]) / dl     // marker "down" unit vector
        val uy = (m.corners[7] - m.corners[1]) / dl
        fun local(x: Float, y: Float) = Pair(((x - cx) * rx + (y - cy) * ry) / side, ((x - cx) * ux + (y - cy) * uy) / side)
        fun image(lx: Float, ly: Float) = Pt(cx + side * (lx * rx + ly * ux), cy + side * (lx * ry + ly * uy))

        // Lines running into the input side: roughly along the marker's x axis, ending near the pins
        class Lead(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {   // x0 < x1, local units
            fun yAt(x: Float) = if (x1 == x0) y0 else y0 + (y1 - y0) * (x - x0) / (x1 - x0)
        }
        val leads = segs.mapNotNull { seg ->
            val (ax, ay) = local(seg.x1, seg.y1)
            val (bx, by) = local(seg.x2, seg.y2)
            val l = if (ax <= bx) Lead(ax, ay, bx, by) else Lead(bx, by, ax, ay)
            val ok = l.x1 - l.x0 >= 0.3f && abs(l.y1 - l.y0) <= 0.2f * (l.x1 - l.x0) &&
                l.x1 in -1.7f..-0.6f && abs(l.yAt(l.x1)) < 1.0f
            if (ok) l else null
        }
        val upper = leads.filter { it.yAt(it.x1) < -0.05f }
        val lower = leads.filter { it.yAt(it.x1) > 0.05f }

        var found: Segment? = null
        search@ for (a in upper) for (b in lower) {
            val hi = minOf(a.x1, b.x1, -0.8f)
            val lo = maxOf(maxOf(a.x0, b.x0) - 0.15f, -3.5f)   // a detected line may stop just short of the corner
            var x = hi
            while (x >= lo) {
                val ya = a.yAt(x)
                val yb = b.yAt(x)
                if (yb - ya in 0.3f..1.4f) {
                    val pa = image(x, ya)
                    val pb = image(x, yb)
                    val piece = Segment(pa.x, pa.y, pb.x, pb.y)
                    if (darkLineFraction(px, piece, s) >= 0.7f) { found = piece; break@search }
                }
                x -= 0.05f
            }
        }
        found?.let { out += it }
    }
    return out
}

// Joins pieces that lie on the same straight line and are touching or nearly touching.
private fun mergeCollinear(segs: List<Segment>, s: Float): List<Segment> {
    val angleTol = Math.toRadians(6.0)
    val offsetTol = 0.15f * s
    val gapTol = WireTuning.LINK_GAP * s

    val result = ArrayList<Segment>()
    for (seg in segs.sortedByDescending { hypot(it.x2 - it.x1, it.y2 - it.y1) }) {
        var cur = seg
        var merged = true
        while (merged) {
            merged = false
            val iter = result.iterator()
            while (iter.hasNext()) {
                val o = iter.next()
                val m = tryMerge(o, cur, angleTol, offsetTol, gapTol)
                if (m != null) {
                    iter.remove()
                    cur = m
                    merged = true
                    break
                }
            }
        }
        result += cur
    }
    return result
}

private fun tryMerge(a: Segment, b: Segment, angleTol: Double, offsetTol: Float, gapTol: Float): Segment? {
    val ax = a.x2 - a.x1
    val ay = a.y2 - a.y1
    val la = hypot(ax, ay)
    if (la == 0f) return null
    val ux = ax / la
    val uy = ay / la

    // Roughly parallel?
    val bx = b.x2 - b.x1
    val by = b.y2 - b.y1
    val angle = atan2(abs(ux * by - uy * bx).toDouble(), (ux * bx + uy * by).toDouble())
    if (minOf(angle, Math.PI - angle) > angleTol) return null

    // Both ends of b close to a's line?
    fun perp(x: Float, y: Float) = abs((x - a.x1) * uy - (y - a.y1) * ux)
    if (perp(b.x1, b.y1) > offsetTol || perp(b.x2, b.y2) > offsetTol) return null

    // Position of each endpoint along a's direction
    fun along(x: Float, y: Float) = (x - a.x1) * ux + (y - a.y1) * uy
    val tb1 = along(b.x1, b.y1)
    val tb2 = along(b.x2, b.y2)

    // Overlapping or a small gap?
    val gap = maxOf(minOf(tb1, tb2) - la, 0f - maxOf(tb1, tb2))
    if (gap > gapTol) return null

    // Keep the two outermost endpoints
    val pts = listOf(
        Triple(0f, a.x1, a.y1), Triple(la, a.x2, a.y2),
        Triple(tb1, b.x1, b.y1), Triple(tb2, b.x2, b.y2)
    )
    val lo = pts.minByOrNull { it.first }!!
    val hi = pts.maxByOrNull { it.first }!!
    return Segment(lo.second, lo.third, hi.second, hi.third)
}