package com.arucogate

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp

@Composable
fun ArucoOverlay(frame: FrameMarkers?, modifier: Modifier = Modifier) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier) {
        val f = frame ?: return@Canvas
        // Map the part of the frame the preview shows onto the view (OverlayMapping.kt), not the whole frame.
        val map = viewMapping(f.width, f.height, f.region, size.width, size.height)
        val scale = map.scale
        val dx = map.dx
        val dy = map.dy
        val ordered = gatesLeftToRight(f.markers)

        // Detected wire pieces
        f.segments.forEach { s ->
            drawLine(
                Color.Cyan,
                Offset(s.x1 * scale + dx, s.y1 * scale + dy),
                Offset(s.x2 * scale + dx, s.y2 * scale + dy),
                strokeWidth = 4f
            )
        }

        // Markers
        f.markers.forEach { m ->
            val pts = (0..3).map {
                Offset(m.corners[it * 2] * scale + dx, m.corners[it * 2 + 1] * scale + dy)
            }
            for (i in 0..3) {
                drawLine(Color.Green, pts[i], pts[(i + 1) % 4], strokeWidth = 6f)
            }
            // Measure first, then draw the finished layout, kept inside the canvas. drawText(textMeasurer, text, topLeft)
            // limits the text to (canvas width - topLeft.x), which is negative for a marker at or past the right edge of
            // the cropped preview and crashed the app ("maxWidth(-178) must be >= than minWidth(0)", device run 26 Nov 2026).
            val layout = textMeasurer.measure(
                ordered.indexOfFirst { it.first === m }.let { idx ->
                    if (idx >= 0) "${ordered[idx].second.name} #${m.id}" else "? #${m.id}"
                },
                style = TextStyle(color = Color.Yellow, fontSize = 22.sp)
            )
            drawText(layout, topLeft = labelPosition(pts[0], layout.size.width.toFloat(), layout.size.height.toFloat(), size.width, size.height))
        }
    }
}

/**
 * Where to draw a label of [w] x [h] that should start at [at], kept inside a canvas of [canvasW] x [canvasH]. A label
 * wider or taller than the canvas starts at 0. Pure function, so the crash fix is unit-tested without a device.
 */
internal fun labelPosition(at: Offset, w: Float, h: Float, canvasW: Float, canvasH: Float): Offset = Offset(
    at.x.coerceIn(0f, maxOf(0f, canvasW - w)),
    at.y.coerceIn(0f, maxOf(0f, canvasH - h))
)
