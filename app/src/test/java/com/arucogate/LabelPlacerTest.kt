package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LabelLayout.kt: labels beside what they name, never on top of each other. */
class LabelPlacerTest {
    private fun touches(a: Region, b: Region) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    @Test fun aLabelGoesOnTheRightWhenThatSpotIsFree() {
        val r = LabelPlacer(1000f, 1000f).place(Region(100f, 100f, 140f, 140f), 60f, 20f, 4f)
        assertEquals(Region(144f, 110f, 204f, 130f), r)
    }

    @Test fun aSecondLabelForTheSameSpot_goesToAnotherSide() {
        val p = LabelPlacer(1000f, 1000f)
        val box = Region(100f, 100f, 140f, 140f)
        val a = p.place(box, 60f, 20f, 4f)
        val b = p.place(box, 60f, 20f, 4f)
        assertFalse("labels touch: $a and $b", touches(a, b))
    }

    @Test fun manyLabelsAroundOneBox_neverTouchEachOther_whileASpotIsFree() {
        val p = LabelPlacer(1000f, 1000f)
        val box = Region(400f, 400f, 440f, 440f)
        val labels = (0 until 4).map { p.place(box, 60f, 20f, 4f) }
        for (i in labels.indices) for (j in i + 1 until labels.size) assertFalse("labels $i and $j touch", touches(labels[i], labels[j]))
    }

    @Test fun aLabelKeepsOffAnOccupiedBox_suchAsARingOrAMarker() {
        val p = LabelPlacer(1000f, 1000f)
        val taken = Region(144f, 100f, 300f, 140f)   // right where the label would go
        p.occupy(taken)
        val r = p.place(Region(100f, 100f, 140f, 140f), 60f, 20f, 4f)
        assertFalse("label touches the occupied box: $r", touches(r, taken))
    }

    @Test fun aLabelNearTheEdge_isMovedBackInsideThePicture() {
        val r = LabelPlacer(200f, 100f).place(Region(160f, 40f, 199f, 60f), 60f, 20f, 4f)
        assertTrue("inside: $r", r.left >= 0f && r.top >= 0f && r.right <= 200f && r.bottom <= 100f)
    }

    @Test fun whenNoSpotIsFree_itFallsBackToTheFirstOne_withoutFailing() {
        val p = LabelPlacer(60f, 20f)   // only one label fits anywhere
        val box = Region(20f, 0f, 40f, 20f)
        p.place(box, 60f, 20f, 0f)
        val r = p.place(box, 60f, 20f, 0f)
        assertEquals(60f, r.width, 1e-4f)
    }
}
