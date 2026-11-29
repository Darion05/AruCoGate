package com.arucogate

// All recognised gates, left to right IN THE CIRCUIT'S OWN FRAME (see BoardFrame): index i in this list = IR node
// "node_${i+1}". The order does not depend on how the board is turned in the photo, so the IR, the port names and the
// generated VHDL are the same whichever way the phone or the sheet is rotated.
fun gatesLeftToRight(markers: List<Marker>): List<Pair<Marker, Gate>> {
    val known = markers.mapNotNull { m -> Gate.fromMarkerId(m.id)?.let { m to it } }
    if (known.size < 2) return known
    val board = boardFrame(markers)
    val side = known.map { it.first.sideLength() }.sorted()[known.size / 2]
    val sorted = known.sortedWith(compareBy({ (m, _) -> m.center().let { board.along(it.first, it.second) } }, { (m, _) -> m.id }))
    // Gates in the same column (their positions along "right" differ by less than 0.3 of a marker side) are ordered
    // top to bottom. The tolerance is applied to groups, not inside a comparator, so the sort stays consistent.
    val out = ArrayList<Pair<Marker, Gate>>(known.size)
    var i = 0
    while (i < sorted.size) {
        val start = sorted[i].first.center().let { board.along(it.first, it.second) }
        var j = i + 1
        while (j < sorted.size && sorted[j].first.center().let { board.along(it.first, it.second) } - start < 0.3f * side) j++
        out += sorted.subList(i, j).sortedWith(compareBy({ (m, _) -> m.center().let { board.across(it.first, it.second) } }, { (m, _) -> m.id }))
        i = j
    }
    return out
}

/**
 * The circuit's own axes, as unit vectors in image coordinates (y down): [rx], [ry] = the direction the circuit is
 * read in ("right"), and "down" = (-ry, rx), perpendicular to it. Positions are measured with [along] and [across].
 */
class BoardFrame(val rx: Float, val ry: Float) {
    val dx: Float get() = -ry
    val dy: Float get() = rx
    fun along(x: Float, y: Float): Float = x * rx + y * ry
    fun across(x: Float, y: Float): Float = x * dx + y * dy

    companion object {
        /** The image's own axes: used when there is no gate marker to learn the direction from. */
        val IMAGE = BoardFrame(1f, 0f)
    }
}

private const val COS_45 = 0.70710678f

/**
 * Finds which way the circuit is turned from ALL the gate markers, not from any single one. Every marker gives a
 * direction: its own "right", top-left corner to top-right corner, which ArUco reports in the marker's own frame, so
 * it turns with the block. The board direction is the one most markers agree with (the candidate with the largest sum
 * of cosines to all of them), averaged over the markers within 45 degrees of it. A block that was set down turned
 * differently is outvoted and does not move the board direction. A perfect tie (for example two markers pointing
 * opposite ways) is broken by the lowest marker ID, never by image position, which changes when the board is turned.
 */
fun boardFrame(markers: List<Marker>): BoardFrame {
    class Dir(val id: Int, val x: Float, val y: Float)
    val dirs = markers.filter { Gate.fromMarkerId(it.id) != null }.mapNotNull { m ->
        val dx = m.corners[2] - m.corners[0]
        val dy = m.corners[3] - m.corners[1]
        val len = kotlin.math.hypot(dx, dy)
        if (len == 0f) null else Dir(m.id, dx / len, dy / len)
    }
    if (dirs.isEmpty()) return BoardFrame.IMAGE
    val scored = dirs.map { c -> c to dirs.sumOf { (c.x * it.x + c.y * it.y).toDouble() } }
    val top = scored.maxOf { it.second }
    val best = scored.filter { it.second >= top - 1e-3 }.minByOrNull { it.first.id }!!.first
    var sx = 0.0
    var sy = 0.0
    for (d in dirs) if (best.x * d.x + best.y * d.y >= COS_45) { sx += d.x; sy += d.y }
    val len = kotlin.math.hypot(sx, sy)
    return if (len < 1e-6) BoardFrame(best.x, best.y) else BoardFrame((sx / len).toFloat(), (sy / len).toFloat())
}

/**
 * The overlay label for one marker (SRS P8A-FR-06: gate types AND marker IDs): "3 NOT #2" = gate number 3 in the IR,
 * type NOT, ArUco marker ID 2. A marker that is not an approved gate shows "? #<id>".
 */
fun markerLabel(number: Int?, gate: Gate?, markerId: Int): String = when {
    gate == null -> "? #$markerId"
    number == null -> "${gate.name} #$markerId"
    else -> "$number ${gate.name} #$markerId"
}

// Marker ID -> gate: the SRS-approved vocabulary (MR-04: AND, OR, NOT, NAND, NOR, XOR).
// XNOR (formerly marker 6) was removed: it is not in the SRS vocabulary, so marker 6 is now
// reported as an unapproved marker (P8A-FR-04). Re-adding it needs an SRS change and P8B agreement.
enum class Gate(val markerId: Int, val inputs: Int) {
    AND(0, 2), OR(1, 2), NOT(2, 1), NAND(3, 2), NOR(4, 2), XOR(5, 2);

    companion object {
        fun fromMarkerId(id: Int): Gate? = values().firstOrNull { it.markerId == id }
    }
}

/**
 * Where each block's wire contacts sit, in marker-side units in the marker's own axes:
 * origin = marker centre, x = +right (TL -> TR), y = +down (TL -> BL).
 * Provisional until the printed block template is approved; change these values only.
 * Used for the review overlay. Pin A/B and input/output classification in Netlist.kt
 * still uses the marker's left/right and upper/lower halves.
 */
object BlockTemplate {
    const val INPUT_X = -0.5f        // input contacts on the left edge
    const val INPUT_A_Y = -0.25f     // 2-input gates: A upper
    const val INPUT_B_Y = 0.25f      //                B lower
    const val SINGLE_INPUT_Y = 0f    // 1-input gates (NOT): centred
    const val OUTPUT_X = 0.5f        // output Z on the right edge
    const val OUTPUT_Y = 0f
}

/** Image-pixel position of a gate pin: p = c + x*R + y*D, with R = TR - TL and D = BL - TL. */
fun pinPosition(m: Marker, gate: Gate, output: Boolean, pin: Int): Pt {
    val (cx, cy) = m.center()
    val rx = m.corners[2] - m.corners[0]
    val ry = m.corners[3] - m.corners[1]
    val dx = m.corners[6] - m.corners[0]
    val dy = m.corners[7] - m.corners[1]
    val x: Float
    val y: Float
    when {
        output -> { x = BlockTemplate.OUTPUT_X; y = BlockTemplate.OUTPUT_Y }
        gate.inputs == 1 -> { x = BlockTemplate.INPUT_X; y = BlockTemplate.SINGLE_INPUT_Y }
        else -> {
            x = BlockTemplate.INPUT_X
            y = if (pin == 0) BlockTemplate.INPUT_A_Y else BlockTemplate.INPUT_B_Y
        }
    }
    return Pt(cx + x * rx + y * dx, cy + x * ry + y * dy)
}

fun Marker.center(): Pair<Float, Float> {
    var x = 0f
    var y = 0f
    for (i in 0..3) {
        x += corners[i * 2]
        y += corners[i * 2 + 1]
    }
    return x / 4f to y / 4f
}
