package com.arucogate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text of the debug dump (DebugReport.kt). Plain Kotlin, no device. */
class DebugReportTest {

    private fun marker(id: Int, cx: Float, cy: Float, side: Float = 40f) = Marker(
        id, listOf(cx - side / 2, cy - side / 2, cx + side / 2, cy - side / 2, cx + side / 2, cy + side / 2, cx - side / 2, cy + side / 2)
    )

    private val and = marker(0, 100f, 100f)
    private val not = marker(2, 300f, 100f)
    private val frame = FrameMarkers(
        listOf(not, and), 1000, 800,
        listOf(Segment(120f, 100f, 280f, 100f), Segment(10f, 50f, 80f, 50f))
    )

    private fun detection(issues: Int) = Detection(
        frame,
        CircuitGraph(
            nodes = listOf(GraphNode("node_1", Gate.AND, and), GraphNode("node_2", Gate.NOT, not)),
            ports = listOf(GraphPort("in_a", PortDirection.IN, Pt(5f, 6f))),
            edges = listOf(GraphEdge("e1", "node_1", "Z", "node_2", "A", "sig_1", Pt(120f, 100f), Pt(280f, 100f), ConnectionKind.GATE_TO_GATE)),
            issues = (1..issues).map { GraphIssue(IssueKind.UNWIRED_INPUT, listOf("node_1"), "problem number $it", Pt(1f, 2f)) }
        )
    )

    @Test fun everyIssueIsListed_notOnlyTheFirstFew() {
        val text = debugReportText("20261126_120000", 1000, 800, detection(12), null)
        for (i in 1..12) assertTrue("issue $i missing", text.contains("problem number $i"))
    }

    @Test fun reportHasTheConnectionListSizesAndMarkerSize() {
        val text = debugReportText("20261126_120000", 1000, 800, detection(0), null)
        assertTrue(text, text.contains("1 AND → 2 NOT, pin A"))
        assertTrue(text.contains("size: 1000 x 800 px"))
        assertTrue(text, text.contains("median marker side: 40.0 px"))
        assertTrue(text.contains("gates: 2, circuit ports: 1, connections: 1, issues: 0"))
        assertTrue("wire piece coordinates", text.contains("(120.0, 100.0) -> (280.0, 100.0)"))
        assertTrue("markers listed left to right", text.indexOf("marker id 0") < text.indexOf("marker id 2"))
    }

    @Test fun reportExplainsThatTheStillAndTheLiveFrameAreFramedDifferently() {
        val text = debugReportText("x", 1, 1, null, null)
        assertTrue(text.contains("FRAMING"))
        assertTrue(text.contains("NOT cropped"))
    }

    @Test fun liveSectionAppearsOnlyWhenThereIsALiveFrame() {
        val live = FrameMarkers(listOf(and), 640, 480, listOf(Segment(1f, 2f, 3f, 4f)))
        val with = debugReportText("x", 1, 1, detection(0), live)
        val without = debugReportText("x", 1, 1, detection(0), null)
        assertTrue(with.contains("size: 640 x 480 px"))
        assertFalse(without.contains("size: 640 x 480 px"))
        assertTrue(without.contains("not available"))
    }

    @Test fun liveNotesAreInTheLiveSection() {
        val live = FrameMarkers(listOf(and), 480, 640)
        val text = debugReportText("x", 1, 1, null, live, liveNotes = listOf("rotation used=90 (from the display)", "analyze() median 41 ms"))
        assertTrue(text.contains("rotation used=90 (from the display)") && text.contains("analyze() median 41 ms"))
        assertTrue(text.indexOf("LIVE FRAME") < text.indexOf("rotation used=90"))
    }

    @Test fun stillNotesAreInTheStillSection() {
        val text = debugReportText("x", 972, 2048, null, null, stillNotes = listOf("cropRect: [0,0][960,720]", "rotation used=90"))
        assertTrue(text.contains("cropRect: [0,0][960,720]") && text.contains("rotation used=90"))
        assertTrue(text.indexOf("== STILL") < text.indexOf("cropRect: [0,0]") && text.indexOf("cropRect: [0,0]") < text.indexOf("== GRAPH"))
    }

    @Test fun noDetectionDoesNotCrashAndTheProblemMessageIsKept() {
        assertTrue(debugReportText("x", 10, 10, null, null).contains("no detection"))
        val failed = detection(0).copy(problem = DetectionProblem("The gate markers are too small", "Move closer"))
        val text = debugReportText("x", 10, 10, failed, null)
        assertTrue(text.contains("The gate markers are too small") && text.contains("Move closer"))
    }
}
