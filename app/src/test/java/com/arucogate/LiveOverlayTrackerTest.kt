package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import java.util.Random

/**
 * LiveOverlayTracker: the live preview must not blink. Pure Kotlin, so no camera, no OpenCV and no device needed.
 * Frames come every 66 ms (about 15 fps); the marker side is 40 px, so one marker side is 40 units of tolerance.
 */
class LiveOverlayTrackerTest {

    private val frameMs = 66L

    private fun marker(id: Int, cx: Float, cy: Float, side: Float = 40f) = Marker(
        id, listOf(cx - side / 2, cy - side / 2, cx + side / 2, cy - side / 2, cx + side / 2, cy + side / 2, cx - side / 2, cy + side / 2)
    )

    private val gate = marker(0, 50f, 200f)
    private val wire = Segment(100f, 200f, 300f, 200f)

    /** One frame at frame number [n]: markers, then wire pieces. Returns what would be drawn. */
    private fun LiveOverlayTracker.frame(n: Int, segs: List<Segment>, markers: List<Marker> = listOf(gate)): List<Segment> {
        val t = n * frameMs
        val held = markers(markers, t)
        return segments(segs, held, t)
    }

    // --- wire pieces -------------------------------------------------------------------------------------------

    @Test fun aPieceSeenInOnlyOneFrame_isNotShown() {
        val tr = LiveOverlayTracker()
        assertTrue(tr.frame(0, listOf(wire)).isEmpty())
        assertTrue(tr.frame(1, emptyList()).isEmpty())
        assertTrue(tr.frame(2, emptyList()).isEmpty())
        assertTrue("one sighting, long gone, must not come back", tr.frame(3, emptyList()).isEmpty())
    }

    @Test fun aPieceSeenInTwoFramesInARow_isShown() {
        val tr = LiveOverlayTracker()
        tr.frame(0, listOf(wire))
        assertEquals(1, tr.frame(1, listOf(wire)).size)
    }

    @Test fun aPieceSeenInTwoOfThreeFrames_isShown() {
        val tr = LiveOverlayTracker()
        tr.frame(0, listOf(wire))
        assertTrue(tr.frame(1, emptyList()).isEmpty())
        assertEquals(1, tr.frame(2, listOf(wire)).size)
    }

    @Test fun aShownPiece_survivesAShortGap_andIsDroppedAfterTheHoldTime() {
        val tr = LiveOverlayTracker(segmentHoldMs = 300)
        tr.frame(0, listOf(wire)); tr.frame(1, listOf(wire))          // shown; last seen at 66 ms
        for (n in 2..5) assertEquals("frame $n, ${n * frameMs - 66} ms after it was last seen", 1, tr.frame(n, emptyList()).size)
        // 66 + 300 = 366 ms; frame 6 is at 396 ms
        assertTrue(tr.frame(6, emptyList()).isEmpty())
    }

    @Test fun reversedEndPoints_areTheSamePiece() {
        val tr = LiveOverlayTracker()
        tr.frame(0, listOf(wire))
        val shown = tr.frame(1, listOf(Segment(wire.x2, wire.y2, wire.x1, wire.y1)))
        assertEquals("one piece, not two", 1, shown.size)
    }

    @Test fun theAAndBWiresIntoOneGate_stayTwoSeparatePieces() {
        // pins A and B are only 0.6 marker sides apart (WireTuning, BlockTemplate): 24 px here
        val a = Segment(100f, 200f, 300f, 200f)
        val b = Segment(100f, 224f, 300f, 224f)
        val tr = LiveOverlayTracker()
        tr.frame(0, listOf(a, b))
        assertEquals(2, tr.frame(1, listOf(a, b)).size)
    }

    @Test fun twoSeparatePiecesOfOneStraightWireWithAWideGap_stayTwoPieces() {
        val left = Segment(100f, 200f, 160f, 200f)
        val right = Segment(300f, 200f, 360f, 200f)       // 140 px gap, 3.5 sides
        val tr = LiveOverlayTracker()
        tr.frame(0, listOf(left, right))
        assertEquals(2, tr.frame(1, listOf(left, right)).size)
    }

    @Test fun smoothing_keepsAJitteringPieceWithinItsJitter() {
        val tr = LiveOverlayTracker()
        val rnd = Random(7)
        var last = emptyList<Segment>()
        for (n in 0 until 40) {
            val j = { (rnd.nextFloat() - 0.5f) * 4f }               // +-2 px
            last = tr.frame(n, listOf(Segment(100f + j(), 200f + j(), 300f + j(), 200f + j())))
        }
        val s = last.single()
        assertTrue(abs(s.y1 - 200f) <= 2f && abs(s.y2 - 200f) <= 2f && abs(s.x1 - 100f) <= 2f && abs(s.x2 - 300f) <= 2f)
    }

    @Test fun reset_forgetsEverythingHeld_soNothingGhostsAfterTheRotationChanges() {
        val tr = LiveOverlayTracker()
        tr.frame(0, listOf(wire)); tr.frame(1, listOf(wire))
        assertEquals(1, tr.frame(2, emptyList()).size)            // held
        tr.reset()
        assertTrue(tr.frame(3, emptyList(), emptyList()).isEmpty())
        assertTrue("held marker is gone too", tr.markers(emptyList(), 3 * frameMs).isEmpty())
    }

    // --- markers -----------------------------------------------------------------------------------------------

    @Test fun oneMarkerOfTwoLost_isHeldOnItsOwn_thenDropped() {
        val a = marker(0, 100f, 100f)
        val b = marker(1, 500f, 100f)
        val tr = LiveOverlayTracker(markerHoldMs = 300)
        tr.markers(listOf(a, b), 0)
        assertEquals("b is lost, but only just", 2, tr.markers(listOf(a), 66).size)
        assertEquals(2, tr.markers(listOf(a), 264).size)
        assertEquals("b has been gone longer than the hold", listOf(a), tr.markers(listOf(a), 396))
    }

    @Test fun twoGatesWithTheSameId_areTrackedSeparately() {
        val a = marker(0, 100f, 100f)
        val b = marker(0, 500f, 100f)                      // same ID: two AND gates
        val tr = LiveOverlayTracker(markerHoldMs = 300)
        tr.markers(listOf(a, b), 0)
        val out = tr.markers(listOf(b), 66)                 // a drops out, b stays
        assertEquals(2, out.size)
        assertTrue(a in out && b in out)
    }

    @Test fun aMarkerThatMovedALittle_leavesNoGhostOutline() {
        val tr = LiveOverlayTracker(markerHoldMs = 300)
        tr.markers(listOf(marker(0, 100f, 100f)), 0)
        val out = tr.markers(listOf(marker(0, 130f, 100f)), 66)   // moved 0.75 side in one frame
        assertEquals(1, out.size)
    }

    @Test fun aMisreadId_leavesNoGhostOutline() {
        val tr = LiveOverlayTracker(markerHoldMs = 300)
        tr.markers(listOf(marker(0, 100f, 100f)), 0)
        val out = tr.markers(listOf(marker(3, 100f, 100f)), 66)   // same place, read as another gate this frame
        assertEquals(listOf(3), out.map { it.id })
    }

    // --- the actual problem: blinking ---------------------------------------------------------------------------

    // --- at the scale the live preview really has --------------------------------------------------------------
    // The live analysis frame is 640x480 (CameraX 1.3.0-rc01 default), so a marker is only about 12-20 px wide there,
    // not the 40 px used above. Pixel jitter is then a big share of every tolerance.

    private class Sim(val s: Float, seed: Long) {
        val rnd = Random(seed)
        val tracker = LiveOverlayTracker()
        val gate = Marker(0, listOf(0f, 0f, s, 0f, s, s, 0f, s))
        /** Detector output for [piece] this frame: found with probability [p], each end off by up to +-[jitter] px. */
        fun detect(piece: Segment, p: Float, jitter: Float, dx: Float = 0f, dy: Float = 0f): List<Segment> {
            if (rnd.nextFloat() >= p) return emptyList()
            val j = { (rnd.nextFloat() - 0.5f) * 2f * jitter }
            return listOf(Segment(piece.x1 + dx + j(), piece.y1 + dy + j(), piece.x2 + dx + j(), piece.y2 + dy + j()))
        }
        fun frame(n: Int, segs: List<Segment>, dx: Float = 0f, dy: Float = 0f): List<Segment> {
            val t = n * 66L
            val g = Marker(0, gate.corners.mapIndexed { i, v -> v + (if (i % 2 == 0) dx else dy) })
            return tracker.segments(segs, tracker.markers(listOf(g), t), t)
        }
    }

    /** Fraction of frames (after warm-up) on which something is drawn, and the number of on/off switches. */
    private fun coverage(s: Float, piece: Segment, p: Float, jitter: Float): Triple<Float, Int, Pair<Float, Int>> {
        val sim = Sim(s, 99)
        var rawOn = 0; var shownOn = 0; var rawSw = 0; var shownSw = 0
        var prevRaw = false; var prevShown = false
        val frames = 400
        for (n in 0 until frames) {
            val raw = sim.detect(piece, p, jitter)
            val shown = sim.frame(n, raw)
            if (n >= 3) {
                if (raw.isNotEmpty()) rawOn++
                if (shown.isNotEmpty()) shownOn++
                if ((raw.isNotEmpty()) != prevRaw) rawSw++
                if ((shown.isNotEmpty()) != prevShown) shownSw++
            }
            prevRaw = raw.isNotEmpty(); prevShown = shown.isNotEmpty()
        }
        val n = (frames - 3).toFloat()
        return Triple(shownOn / n, shownSw, Pair(rawOn / n, rawSw))
    }

    @Test fun longWire_atLivePixelSizes_blinksLess_andIsDrawnAtLeastAsOftenAsRaw() {
        for (s in listOf(12f, 16f, 20f)) {
            val (shown, shownSw, raw) = coverage(s, Segment(2 * s, 4 * s, 7 * s, 4 * s), p = 0.6f, jitter = 1.5f)
            println("marker $s px, long wire: drawn ${(shown * 100).toInt()} % (raw ${(raw.first * 100).toInt()} %), switches $shownSw (raw ${raw.second})")
            assertTrue("s=$s: drawn $shown, raw ${raw.first}", shown >= raw.first)
            assertTrue("s=$s: switches $shownSw vs raw ${raw.second}", shownSw * 5 <= raw.second)
        }
    }

    @Test fun shortPiece_atLivePixelSizes_isDrawnAtLeastAsOftenAsRaw() {
        // 0.6 marker sides: about the shortest piece the detector reports (MIN_SEGMENT is 0.5), e.g. a pin bridge.
        // Pixel jitter tilts a piece this short by a lot, so matching must not depend on its angle.
        for (s in listOf(12f, 16f, 20f)) {
            val (shown, shownSw, raw) = coverage(s, Segment(3 * s, 4 * s, 3 * s + 0.6f * s, 4 * s), p = 0.7f, jitter = 1.5f)
            println("marker $s px, short piece: drawn ${(shown * 100).toInt()} % (raw ${(raw.first * 100).toInt()} %), switches $shownSw (raw ${raw.second})")
            assertTrue("s=$s: drawn $shown, raw ${raw.first}", shown >= raw.first)
            assertTrue("s=$s: switches $shownSw vs raw ${raw.second}", shownSw * 2 <= raw.second)
        }
    }

    @Test fun cameraMotion_doesNotDoubleTheLines() {
        // Marker and wire both slide by 0.4 marker sides per frame (a quick pan): along the wire, across it (the
        // worst case: it changes the wire's offset from its own track), and diagonally. One wire must stay one wire.
        val directions = mapOf("along" to (1f to 0f), "across" to (0f to 1f), "diagonal" to (0.7f to 0.7f))
        for (s in listOf(16f, 40f)) for ((name, d) in directions) {
            val sim = Sim(s, 5)
            val wire = Segment(2 * s, 4 * s, 7 * s, 4 * s)
            var worst = 0
            var absent = 0
            for (n in 0 until 30) {
                val dx = d.first * n * 0.4f * s
                val dy = d.second * n * 0.4f * s
                val out = sim.frame(n, sim.detect(wire, 1f, 1f, dx, dy), dx, dy)
                if (n >= 3) { worst = maxOf(worst, out.size); if (out.isEmpty()) absent++ }
            }
            println("pan $name, marker $s px: most lines drawn at once $worst, frames with none $absent")
            assertEquals("s=$s, pan $name: most lines drawn at once", 1, worst)
            assertEquals("s=$s, pan $name: frames with no line", 0, absent)
        }
    }

    /**
     * A wire that the detector finds on only 60 % of frames, at random, with 1-2 px of jitter (a borderline piece).
     * Counts how often what is drawn switches on or off. Seeded, so the numbers are repeatable.
     * This is a simulation of the cause, not a measurement on the phone.
     */
    @Test fun aBorderlineWire_blinksFarLessThroughTheTracker() {
        val tr = LiveOverlayTracker()
        val rnd = Random(2026)
        var rawOn = false; var shownOn = false
        var rawSwitches = 0; var shownSwitches = 0
        var shownFrames = 0
        val frames = 300
        val warmUp = 3
        for (n in 0 until frames) {
            val found = rnd.nextFloat() < 0.6f
            val j = { (rnd.nextFloat() - 0.5f) * 3f }
            val raw = if (found) listOf(Segment(100f + j(), 200f + j(), 300f + j(), 200f + j())) else emptyList()
            val shown = tr.frame(n, raw)
            if (n < warmUp) { rawOn = raw.isNotEmpty(); shownOn = shown.isNotEmpty(); continue }
            if ((raw.isNotEmpty()) != rawOn) rawSwitches++
            if ((shown.isNotEmpty()) != shownOn) shownSwitches++
            rawOn = raw.isNotEmpty(); shownOn = shown.isNotEmpty()
            if (shown.isNotEmpty()) shownFrames++
        }
        println("borderline wire, $frames frames: raw switched $rawSwitches times, tracked switched $shownSwitches times, " +
            "drawn on ${shownFrames * 100 / (frames - warmUp)} % of frames")
        // Measured with this seed (not a guess): raw 141 switches, tracked 10, drawn on 94 % of frames (raw: 60 %).
        // The 10 are runs of 5 or more missed frames in a row (330 ms or more at 15 fps), which is longer than the
        // 300 ms hold, so the piece is dropped as designed. Bounds below leave some margin around the measured values.
        assertTrue("raw should blink a lot to make this a fair test, was $rawSwitches", rawSwitches > 100)
        assertTrue("tracked switched $shownSwitches times (raw $rawSwitches)", shownSwitches * 10 <= rawSwitches)
        assertTrue("drawn on $shownFrames of ${frames - warmUp} frames", shownFrames >= (frames - warmUp) * 90 / 100)
    }
}
