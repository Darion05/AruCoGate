package com.arucogate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlin.math.hypot
import kotlin.math.min

/**
 * Review step (SRS P8A-FR-06..08). Shows the captured still, not the live preview,
 * with the detected blocks and connections drawn over it.
 *
 * The photo can be zoomed (pinch, drag; double-tap resets) to check the connections. An arrow between the photo and
 * the text hides all text (only the photo and the buttons stay) and shows it again; message details are capped in
 * height and scroll, so the photo keeps most of the screen.
 */
@Composable
fun ReviewScreen(
    photo: BitmapPhoto,
    detection: Detection?,
    problem: DetectionProblem?,
    detecting: Boolean,
    onRetake: () -> Unit,
    onApprove: () -> Unit,
    warningsAcknowledged: Boolean = false,
    onAcknowledgeWarnings: (Boolean) -> Unit = {},
    /** Debuggable builds only (null hides the button): writes the photo and detection data to a folder. */
    onSaveDebug: (() -> Unit)? = null,
    savingDebug: Boolean = false
) {
    val warnings = detection?.graph?.warnings.orEmpty()
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
    ) {
        var zoom by remember(photo) { mutableStateOf(1f) }
        var pan by remember(photo) { mutableStateOf(Offset.Zero) }
        var box by remember { mutableStateOf(IntSize.Zero) }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { box = it }
                .pointerInput(photo) {
                    detectTransformGestures { _, dragged, scale, _ ->
                        zoom = (zoom * scale).coerceIn(1f, 6f)
                        val maxX = (zoom - 1f) * box.width / 2f
                        val maxY = (zoom - 1f) * box.height / 2f
                        pan = Offset((pan.x + dragged.x).coerceIn(-maxX, maxX), (pan.y + dragged.y).coerceIn(-maxY, maxY))
                    }
                }
                .pointerInput(photo) {
                    detectTapGestures(onDoubleTap = { zoom = 1f; pan = Offset.Zero })
                }
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y)
            ) {
                val image = remember(photo) { photo.bitmap.asImageBitmap() }
                Image(
                    bitmap = image,
                    contentDescription = "Captured photo",
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                )
                if (detection != null) {
                    DetectionOverlay(detection, photo.width, photo.height, Modifier.fillMaxSize(), zoom)
                }
            }
            if (detecting) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }

        // The arrow between the photo and the text lowers all text (only the photo and the buttons stay) and
        // raises it again.
        var textShown by rememberSaveable { mutableStateOf(true) }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = { textShown = !textShown },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(40.dp)
            ) {
                Icon(
                    if (textShown) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                    contentDescription = if (textShown) "Hide the text, show only the photo" else "Show the text",
                    tint = Color.White
                )
            }
            if (textShown) {
                when {
                problem != null -> MessageCard(
                    title = problem.message,
                    background = MaterialTheme.colorScheme.errorContainer,
                    text = MaterialTheme.colorScheme.onErrorContainer
                ) {
                    Text(problem.nextAction, color = MaterialTheme.colorScheme.onErrorContainer)
                }
                detecting -> Text("Finding blocks and wires…", color = Color.White)
                detection != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Same numbers as the export screen: all come from detection.graph.
                    Text(
                        "This will be exported: ${detection.nodeCount} gate(s), ${detection.portCount} " +
                            "circuit port(s) and ${detection.edgeCount} connection(s). Check they match " +
                            "your board. If anything is wrong, fix the board and retake.",
                        color = Color.White
                    )
                    Text(
                        "Pinch the photo to zoom, double-tap to reset. Gates are numbered left to right.",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (warnings.isNotEmpty()) WarningsCard(warnings, warningsAcknowledged, onAcknowledgeWarnings)
                    ConnectionList(detection.graph)
                }
                }
            }

            if (onSaveDebug != null && !detecting) {
                TextButton(
                    onClick = onSaveDebug,
                    enabled = !savingDebug,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text(if (savingDebug) "Saving…" else "Save debug files", color = Color.White.copy(alpha = 0.8f)) }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = onRetake, modifier = Modifier.weight(1f)) {
                    Text("Retake", color = Color.White)
                }
                if (problem == null) {
                    Button(
                        onClick = onApprove,
                        enabled = !detecting && detection != null &&
                            (warnings.isEmpty() || warningsAcknowledged),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (warnings.isEmpty()) "Approve" else "Approve with warnings") }
                }
            }
        }
    }
}

/**
 * A message card: bold [title], then [details] capped in height (they scroll), so the photo above keeps most of
 * the screen. [footer] (the warnings' acknowledgement checkbox) is always shown.
 */
@Composable
private fun MessageCard(
    title: String,
    background: Color,
    text: Color,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    details: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(title, color = text, fontWeight = FontWeight.Bold)
        Column(
            Modifier
                .heightIn(max = 160.dp)
                .verticalScroll(rememberScrollState())
                .padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = details
        )
        footer?.invoke(this)
    }
}

/** The connections as plain text ("1 NOR → 2 AND, pin A"), shown on request, to check against the board. */
@Composable
private fun ConnectionList(graph: CircuitGraph) {
    val lines = remember(graph) { graph.connectionLines() }
    if (lines.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        TextButton(onClick = { open = !open }) {
            Text(if (open) "Hide connections" else "Show connections (${lines.size})")
        }
        if (open) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 140.dp)
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp)
            ) {
                lines.forEach { Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/**
 * Draws detection results in image-pixel coordinates over an image shown with
 * ContentScale.Fit + Alignment.Center. The still is already rotated upright at
 * capture time, so only scale and letterbox offset are needed:
 *   s = min(W / w, H / h),  dx = (W - w*s) / 2,  dy = (H - h*s) / 2
 *
 * [zoom] is the user's pinch zoom on the parent; lines and labels are divided by it so they keep their size on
 * screen. The wires are drawn where they really are in the photo, thick, in the colour of their signal (inputs blue,
 * outputs orange, each signal between gates its own colour, contention red; see SignalColors). A ring marks where each
 * connection reaches its pin and a ring marks each circuit port; gates are labelled with their number (left to right in
 * the circuit's own frame, as in the IR) and type. Labels never overlap (see LabelPlacer).
 */
@Composable
fun DetectionOverlay(
    detection: Detection,
    imageWidth: Int,
    imageHeight: Int,
    modifier: Modifier = Modifier,
    zoom: Float = 1f
) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier) {
        if (imageWidth <= 0 || imageHeight <= 0) return@Canvas
        val z = zoom.coerceAtLeast(1f)
        val s = min(size.width / imageWidth, size.height / imageHeight)
        val dx = (size.width - imageWidth * s) / 2f
        val dy = (size.height - imageHeight * s) / 2f
        fun toScreen(x: Float, y: Float) = Offset(x * s + dx, y * s + dy)
        fun ptToScreen(p: Pt) = toScreen(p.x, p.y)

        val graph = detection.graph
        val line = 6.dp.toPx() / z
        val ring = 6.dp.toPx() / z
        val colors = SignalColors.signalColors(graph)

        // The wires, where they really are, in the colour of their signal
        if (graph.wires.isNotEmpty()) {
            graph.wires.forEach { w ->
                val c = Color(SignalColors.of(w, colors)).copy(alpha = 0.9f)
                w.segments.forEach { sg ->
                    drawLine(c, toScreen(sg.x1, sg.y1), toScreen(sg.x2, sg.y2), strokeWidth = line, cap = StrokeCap.Round)
                }
            }
        } else {
            // No wire pieces recorded: straight lines between the connection's ends
            graph.edges.forEach { e ->
                drawLine(Color(SignalColors.of(e, colors)), ptToScreen(e.from), ptToScreen(e.to), strokeWidth = line, cap = StrokeCap.Round)
            }
        }
        // Where each connection reaches its pin
        graph.edges.forEach { e ->
            drawCircle(Color(SignalColors.of(e, colors)), radius = ring, center = ptToScreen(e.to), style = Stroke(width = 2.dp.toPx() / z))
        }
        // Missing or conflicting connections: hollow ring at the affected pin.
        graph.issues.forEach { issue ->
            val c = ptToScreen(issue.at)
            val color = if (issue.kind == IssueKind.UNWIRED_INPUT || issue.kind == IssueKind.UNWIRED_OUTPUT) WARN else Color.Red
            drawCircle(color, radius = 11.dp.toPx() / z, center = c, style = Stroke(width = 3.dp.toPx() / z))
        }

        // Labels go last, on top of everything. Markers, pin rings, port rings and problem rings are obstacles: a label is
        // put beside what it names on the first side (right, left, above, below) where it touches none of them and no
        // label already placed.
        val placer = LabelPlacer(size.width, size.height)
        val gap = 3.dp.toPx() / z
        val pad = 2.dp.toPx() / z
        val numberOf = graph.nodes.associate { it.marker to (gateNumber(it.id) ?: 0) }
        val markerBoxes = detection.frame.markers.map { m ->
            val pts = (0..3).map { toScreen(m.corners[it * 2], m.corners[it * 2 + 1]) }
            val color = if (Gate.fromMarkerId(m.id) != null) Color.Green else Color.Red
            for (i in 0..3) drawLine(color, pts[i], pts[(i + 1) % 4], strokeWidth = 2.dp.toPx() / z)
            Region(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
        }
        markerBoxes.forEach { placer.occupy(it) }
        graph.edges.forEach { e -> ptToScreen(e.to).let { placer.occupy(Region(it.x - ring, it.y - ring, it.x + ring, it.y + ring)) } }
        graph.issues.forEach { i -> ptToScreen(i.at).let { r -> 11.dp.toPx().div(z).let { placer.occupy(Region(r.x - it, r.y - it, r.x + it, r.y + it)) } } }
        val portRing = ring * 1.4f
        graph.ports.forEach { p ->
            val at = ptToScreen(p.freeEnd)
            val color = if (p.direction == PortDirection.IN) PORT_IN else PORT_OUT
            drawCircle(color, radius = portRing, center = at, style = Stroke(width = 3.dp.toPx() / z))
            placer.occupy(Region(at.x - portRing, at.y - portRing, at.x + portRing, at.y + portRing))
        }

        detection.frame.markers.forEachIndexed { k, m ->
            val gate = Gate.fromMarkerId(m.id)
            val color = if (gate != null) Color.Green else Color.Red
            val label = markerLabel(numberOf[m], gate, m.id)
            val box = markerBoxes[k]
            val fontPx = ((box.right - box.left) * z * 0.42f).coerceIn(9.sp.toPx(), 14.sp.toPx()) / z
            val layout = textMeasurer.measure(label, TextStyle(color = Color.Black, fontSize = fontPx.toSp(), fontWeight = FontWeight.Bold))
            val r = placer.place(box, layout.size.width + 2 * pad, layout.size.height + 2 * pad, gap)
            drawRect(color.copy(alpha = 0.85f), topLeft = Offset(r.left, r.top), size = Size(r.width, r.height))
            drawText(layout, topLeft = Offset(r.left + pad, r.top + pad))
        }
        val portStyle = TextStyle(color = Color.Black, fontSize = (12 / z).sp, fontWeight = FontWeight.Bold)
        graph.ports.forEach { p ->
            val color = if (p.direction == PortDirection.IN) PORT_IN else PORT_OUT
            val at = ptToScreen(p.freeEnd)
            val layout = textMeasurer.measure(p.name, portStyle)
            val box = Region(at.x - portRing, at.y - portRing, at.x + portRing, at.y + portRing)
            val r = placer.place(box, layout.size.width + 2 * pad, layout.size.height + 2 * pad, gap)
            drawRect(color, topLeft = Offset(r.left, r.top), size = Size(r.width, r.height))
            drawText(layout, topLeft = Offset(r.left + pad, r.top + pad))
        }
    }
}

private val PORT_IN = Color(SignalColors.INPUT)
private val PORT_OUT = Color(SignalColors.OUTPUT)
private val WARN = Color(SignalColors.WARNING)


/**
 * Lists every missing or conflicting connection that will be exported as-is, and asks the
 * user to acknowledge them before Approve is enabled (P8A-UR-02, P8A-UR-05).
 */
@Composable
private fun WarningsCard(
    warnings: List<GraphIssue>,
    acknowledged: Boolean,
    onAcknowledge: (Boolean) -> Unit
) {
    val ink = Color(0xFF5C4300)
    MessageCard(
        title = "${warnings.size} connection problem(s) found. They will be exported unchanged and " +
            "P8B will reject the circuit:",
        background = Color(0xFFFFF3CD),
        text = ink,
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = acknowledged, onCheckedChange = onAcknowledge)
                Text("Export anyway, with these problems", color = ink)
            }
        }
    ) {
        warnings.take(MAX_LISTED).forEach { Text("• ${it.message}", color = ink) }
        if (warnings.size > MAX_LISTED) Text("…and ${warnings.size - MAX_LISTED} more.", color = ink)
        Text("Best fix: correct the wiring on the board and retake.", color = ink)
    }
}

private const val MAX_LISTED = 4
