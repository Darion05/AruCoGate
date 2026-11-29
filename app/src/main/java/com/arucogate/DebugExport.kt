package com.arucogate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/*
 * Debug dump: the "Save debug files" button on the review screen and the "Save timing report" button on the result
 * screen. Both exist only while hidden developer mode is on (DeveloperMode.kt), in debug and release builds alike.
 *
 * SRS note (for the group to decide, nothing here changes the SRS): P8J-SEC-01 says working files use internal
 * app-private storage and copies are released only by an explicit export, and P8A-FR-01 says the still is retained
 * for the session. These diagnostic files are not working files (SRS 3.5.1), but they do write the photo and detection
 * data to the app's own folder on external storage, so this is a diagnostic exception. It happens only on an explicit
 * tap in developer mode, needs no permission and no network, and it never overwrites or deletes an earlier dump
 * (P8J-SEC-03).
 *
 * Folder: <external files dir>/debug/<yyyyMMdd_HHmmss>/ , normally
 *   /sdcard/Android/data/com.arucogate/files/debug/<stamp>/
 * which `adb pull` can read without any permission.
 */

/** The live analysis frame and what the tracker drew on it, taken from ONE analyze() call. Immutable. */
class LiveSnapshot(val width: Int, val height: Int, val gray: ByteArray, val frame: FrameMarkers, val notes: List<String> = emptyList())

/** Latest live frame. Written by ArucoAnalyzer only in developer mode; read when the shutter is pressed. */
object LiveDebug {
    @Volatile
    var latest: LiveSnapshot? = null
}

/**
 * Writes one dump into a NEW folder and returns it:
 *   still_raw.png      the exact bitmap the detector analysed (lossless, so the desktop pipeline can re-run on it)
 *   still_overlay.png  the same picture with wire pieces (cyan), markers (green), connections (magenta),
 *                      circuit ports (blue) and problems (red) drawn on it
 *   live_raw.png       the live analysis frame at the shutter press (about 640x480, whole camera frame)
 *   live_overlay.png   the same with the tracked markers and wire pieces
 *   report.txt         counts, every issue, the connection list, sizes and all wire-piece coordinates
 *   ir.json            the IR for this detection (same function as the export; nothing is sent to P8B)
 * Call this off the main thread. [still] is only read, never recycled.
 */
private fun debugRoot(context: Context): File {
    check(DeveloperMode.instance.enabled) { "Debug export requires developer mode" }
    val root = File(context.getExternalFilesDir(null) ?: throw IOException("No external files folder on this device"), "debug")
    if (!root.isDirectory && !root.mkdirs() && !root.isDirectory) throw IOException("Could not create the folder ${root.path}")
    return root
}

/** A separate result report links to any review dump using the same capture ID. */
internal fun saveDebugTiming(context: Context, report: DebugTimingReport): File {
    val root = debugRoot(context)
    val prefix = "result_${report.captureId}_${report.resultAttempt}_"
    return File.createTempFile(prefix, ".txt", root).apply { writeText(report.text(), Charsets.UTF_8) }
}

fun saveDebugBundle(
    context: Context, live: LiveSnapshot?, still: Bitmap, detection: Detection?,
    stillNotes: List<String> = emptyList(), timingText: String? = null
): File {
    val root = debugRoot(context)
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    var n = 1
    var dir: File
    while (true) {   // a name in use gets a suffix: an earlier dump is never overwritten
        dir = File(root, if (n == 1) stamp else "${stamp}_$n")
        if (dir.mkdir()) break
        n++
    }

    savePng(still, File(dir, "still_raw.png"))
    val overlay = still.copy(Bitmap.Config.ARGB_8888, true)
    try {
        drawOverlay(Canvas(overlay), overlay.width, overlay.height, detection?.frame, detection?.graph)
        savePng(overlay, File(dir, "still_overlay.png"))
    } finally {
        overlay.recycle()
    }

    if (live != null) {
        val raw = grayToBitmap(live)
        try {
            savePng(raw, File(dir, "live_raw.png"))
            drawOverlay(Canvas(raw), raw.width, raw.height, live.frame, null)
            savePng(raw, File(dir, "live_overlay.png"))
        } finally {
            raw.recycle()
        }
    }

    File(dir, "report.txt").writeText(debugReportText(stamp, still.width, still.height, detection, live?.frame, liveNotes = live?.notes.orEmpty(), stillNotes = stillNotes, timingText = timingText), Charsets.UTF_8)
    detection?.graph?.let { File(dir, "ir.json").writeText(toIrJson(it, "debug_dump"), Charsets.UTF_8) }
    return dir
}

private fun savePng(bitmap: Bitmap, file: File) {
    file.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Could not write ${file.name}") }
}

private fun grayToBitmap(live: LiveSnapshot): Bitmap {
    val px = IntArray(live.width * live.height) { i ->
        val g = live.gray[i].toInt() and 0xFF
        Color.argb(255, g, g, g)
    }
    // Created empty (mutable) and filled, because createBitmap(IntArray, ...) is documented as immutable and we draw on it.
    return Bitmap.createBitmap(live.width, live.height, Bitmap.Config.ARGB_8888).also {
        it.setPixels(px, 0, live.width, 0, 0, live.width, live.height)
    }
}

/**
 * Draws the detection over a picture [w] x [h], in the same style and colours as the review screen: the wires where they
 * really are, thick, in the colour of their signal (SignalColors); a ring where each connection reaches its pin; a ring and a
 * label at each circuit port; a red ring at each problem; green marker outlines with the gate number and type. Labels never
 * overlap (LabelPlacer). With no graph (no detection) the detected wire pieces are drawn in cyan.
 */
private fun drawOverlay(canvas: Canvas, w: Int, h: Int, frame: FrameMarkers?, graph: CircuitGraph?) {
    val thin = max(1.5f, max(w, h) / 800f)
    val wireW = max(3f, max(w, h) / 350f)
    val text = max(12f, max(w, h) / 80f)
    fun paint(color: Int, width: Float, style: Paint.Style = Paint.Style.STROKE) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; strokeWidth = width; this.style = style; strokeCap = Paint.Cap.ROUND
    }
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = text; style = Paint.Style.FILL; isFakeBoldText = true }
    val colors = graph?.let { SignalColors.signalColors(it) }.orEmpty()
    val pad = text * 0.2f
    val placer = LabelPlacer(w.toFloat(), h.toFloat())

    /** A label beside [box], on a filled background in [back], where it touches no earlier label. */
    fun tag(s: String, box: RectF, back: Int) {
        val r = placer.place(Region(box.left, box.top, box.right, box.bottom), label.measureText(s) + 2 * pad, text + 2 * pad, thin * 3f)
        canvas.drawRect(r.left, r.top, r.right, r.bottom, paint(back, 0f, Paint.Style.FILL))
        canvas.drawText(s, r.left + pad, r.bottom - pad * 1.4f, label)
    }

    frame?.region?.let { canvas.drawRect(it.left, it.top, it.right, it.bottom, paint(Color.WHITE, thin)) }   // what the preview showed
    if (graph != null && graph.wires.isNotEmpty()) {
        graph.wires.forEach { wire ->
            val p = paint(SignalColors.of(wire, colors), wireW)
            wire.segments.forEach { canvas.drawLine(it.x1, it.y1, it.x2, it.y2, p) }
        }
    } else {
        val p = paint(SignalColors.FALLBACK, wireW)
        frame?.segments?.forEach { canvas.drawLine(it.x1, it.y1, it.x2, it.y2, p) }
    }

    graph?.edges?.forEach { e ->
        val r = wireW * 1.6f
        canvas.drawCircle(e.to.x, e.to.y, r, paint(SignalColors.of(e, colors), thin * 1.5f))   // where the connection reaches its pin
        placer.occupy(Region(e.to.x - r, e.to.y - r, e.to.x + r, e.to.y + r))
    }
    graph?.issues?.forEach {
        val r = wireW * 3f
        canvas.drawCircle(it.at.x, it.at.y, r, paint(Color.RED, thin * 2f))
        placer.occupy(Region(it.at.x - r, it.at.y - r, it.at.x + r, it.at.y + r))
    }
    graph?.ports?.forEach { p ->
        val c = if (p.direction == PortDirection.IN) SignalColors.INPUT else SignalColors.OUTPUT
        val r = wireW * 2.2f
        canvas.drawCircle(p.freeEnd.x, p.freeEnd.y, r, paint(c, thin * 2f))
        placer.occupy(Region(p.freeEnd.x - r, p.freeEnd.y - r, p.freeEnd.x + r, p.freeEnd.y + r))
    }
    // Marker outlines, then (markers are obstacles too) every label last, so nothing is drawn over a label.
    val outline = paint(Color.GREEN, thin * 1.5f)
    val boxes = frame?.markers?.map { m ->
        for (i in 0..3) {
            val j = (i + 1) % 4
            canvas.drawLine(m.corners[i * 2], m.corners[i * 2 + 1], m.corners[j * 2], m.corners[j * 2 + 1], outline)
        }
        val xs = (0..3).map { m.corners[it * 2] }
        val ys = (0..3).map { m.corners[it * 2 + 1] }
        RectF(xs.min(), ys.min(), xs.max(), ys.max()).also { placer.occupy(Region(it.left, it.top, it.right, it.bottom)) }
    }.orEmpty()

    val numbers = graph?.nodes?.associate { it.marker to (gateNumber(it.id) ?: 0) }.orEmpty()
    frame?.markers?.forEachIndexed { k, m ->
        tag(markerLabel(numbers[m], Gate.fromMarkerId(m.id), m.id), boxes[k], Color.argb(217, 0, 255, 0))
    }
    graph?.ports?.forEach { p ->
        val c = if (p.direction == PortDirection.IN) SignalColors.INPUT else SignalColors.OUTPUT
        val r = wireW * 2.2f
        tag(p.name, RectF(p.freeEnd.x - r, p.freeEnd.y - r, p.freeEnd.x + r, p.freeEnd.y + r), c)
    }
}
