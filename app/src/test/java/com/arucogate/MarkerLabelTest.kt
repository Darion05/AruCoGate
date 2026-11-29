package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SRS P8A-FR-06 (SRS v1.0 Draft 2): the review overlay shows gate types and marker IDs. */
class MarkerLabelTest {

    // ---- P8A-FR-06: the overlay shows gate types AND marker IDs ----

    @Test fun markerLabel_showsTheGateNumber_theType_andTheMarkerId() {
        assertEquals("3 NOT #2", markerLabel(3, Gate.NOT, 2))
        assertEquals("1 NOR #4", markerLabel(1, Gate.NOR, 4))
        assertEquals("8 XOR #5", markerLabel(8, Gate.XOR, 5))
    }

    @Test fun markerLabel_everyApprovedGate_carriesItsOwnMarkerId() {
        for (g in Gate.values()) assertTrue(markerLabel(1, g, g.markerId).endsWith("#${g.markerId}"))
    }

    @Test fun markerLabel_aMarkerThatIsNotAGate_isStillShownWithItsId() {
        assertEquals("? #7", markerLabel(null, null, 7))
        assertEquals("? #7", markerLabel(2, null, 7))
    }

    @Test fun markerLabel_withoutANumber_keepsTypeAndId() = assertEquals("AND #0", markerLabel(null, Gate.AND, 0))
}
