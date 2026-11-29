package com.arucogate

import kotlin.math.cos
import kotlin.math.sin

/**
 * A five-gate circuit (NOR, AND, NOT, XOR, NAND, left to right on the sheet) with bent wires between the gates, a
 * free-ended wire into every other pin and one output wire, plus helpers that turn the whole photo the way a phone
 * or a sheet can be turned. Used by the orientation tests: the logical circuit never changes, only how it is turned.
 */
fun sampleCircuit(): Pair<List<Block>, List<Segment>> {
    val gap = 7 * SIDE
    val nor = Block(Gate.NOR.markerId, 1000f, 1500f)
    val and = Block(Gate.AND.markerId, 1000f + gap, 1500f)
    val not = Block(Gate.NOT.markerId, 1000f + 2 * gap, 1500f)
    val xor = Block(Gate.XOR.markerId, 1000f + 3 * gap, 1500f)
    val nand = Block(Gate.NAND.markerId, 1000f + 4 * gap, 1500f)
    val segs = inputWire(nor, 0) + inputWire(nor, 1) +
        link(nor, and, 0) + inputWire(and, 1) +
        link(and, not, 0) +
        link(not, xor, 0) + inputWire(xor, 1) +
        link(xor, nand, 0) + inputWire(nand, 1) +
        outputWire(nand)
    return listOf(nor, and, not, xor, nand) to segs
}

/** The whole picture turned by [deg] degrees about (cx, cy). Marker corner ORDER is kept: ArUco reports it in the marker's own frame. */
fun turned(f: FrameMarkers, deg: Double, cx: Float = 2000f, cy: Float = 1500f): FrameMarkers {
    val c = cos(Math.toRadians(deg)).toFloat()
    val s = sin(Math.toRadians(deg)).toFloat()
    fun x(px: Float, py: Float) = cx + (px - cx) * c - (py - cy) * s
    fun y(px: Float, py: Float) = cy + (px - cx) * s + (py - cy) * c
    val markers = f.markers.map { m ->
        Marker(m.id, (0..3).flatMap { i -> listOf(x(m.corners[i * 2], m.corners[i * 2 + 1]), y(m.corners[i * 2], m.corners[i * 2 + 1])) })
    }
    val segments = f.segments.map { Segment(x(it.x1, it.y1), y(it.x1, it.y1), x(it.x2, it.y2), y(it.x2, it.y2)) }
    return FrameMarkers(markers, f.width, f.height, segments)
}
