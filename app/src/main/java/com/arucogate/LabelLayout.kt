package com.arucogate

/**
 * Puts text labels beside the things they name without letting two labels touch. Used by the review screen and by the
 * debug dump, so both lay labels out the same way. Plain Kotlin, so it is unit-tested on the JVM.
 *
 * One placer is used for one picture: [place] remembers every label it has handed out, and [occupy] adds things that labels must also keep off. A label is tried on the right of
 * what it names, then on the left, above, and below; the first spot that touches no earlier label wins. If none is free,
 * the first spot (right) is used. Every spot is moved back inside the picture ([width] x [height]) if it sticks out.
 */
class LabelPlacer(private val width: Float, private val height: Float) {
    private val placed = ArrayList<Region>()

    /** Marks [box] as taken (a ring, a marker): labels placed later keep off it, as they keep off other labels. */
    fun occupy(box: Region) { placed += box }

    /** The rectangle for a label of [w] x [h] that names [box], with [gap] between them. */
    fun place(box: Region, w: Float, h: Float, gap: Float): Region {
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        val spots = listOf(
            Region(box.right + gap, cy - h / 2, box.right + gap + w, cy + h / 2),
            Region(box.left - gap - w, cy - h / 2, box.left - gap, cy + h / 2),
            Region(cx - w / 2, box.top - gap - h, cx + w / 2, box.top - gap),
            Region(cx - w / 2, box.bottom + gap, cx + w / 2, box.bottom + gap + h)
        ).map(::inside)
        val spot = spots.firstOrNull { c -> placed.none { touches(it, c) } } ?: spots[0]
        placed += spot
        return spot
    }

    private fun inside(r: Region): Region {
        val dx = when { r.left < 0f -> -r.left; r.right > width -> width - r.right; else -> 0f }
        val dy = when { r.top < 0f -> -r.top; r.bottom > height -> height - r.bottom; else -> 0f }
        return Region(r.left + dx, r.top + dy, r.right + dx, r.bottom + dy)
    }

    private fun touches(a: Region, b: Region) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}
