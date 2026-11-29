package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** CameraRotation.kt: turning a camera frame upright the way the display (and so the preview) is upright. */
class CameraRotationTest {
    // Surface.ROTATION_0..3 = 0..3. A typical phone's back camera sensor is mounted at 90 degrees.

    @Test fun portraitPhone_withSensor90_rotatesTheFrame90() = assertEquals(90, rotationForDisplay(90, 0))

    @Test fun landscapeLeft_needsNoRotation() = assertEquals(0, rotationForDisplay(90, 1))

    @Test fun upsideDownPortrait_rotates270() = assertEquals(270, rotationForDisplay(90, 2))

    @Test fun landscapeRight_rotates180() = assertEquals(180, rotationForDisplay(90, 3))

    @Test fun sensor270_isTheMirrorImage() {
        assertEquals(270, rotationForDisplay(270, 0))
        assertEquals(180, rotationForDisplay(270, 1))
        assertEquals(90, rotationForDisplay(270, 2))
        assertEquals(0, rotationForDisplay(270, 3))
    }

    @Test fun sensor0_and_180_alsoGiveAValueInRange() {
        for (sensor in listOf(0, 90, 180, 270)) for (d in 0..3) {
            val r = rotationForDisplay(sensor, d)!!
            assert(r in listOf(0, 90, 180, 270)) { "sensor $sensor display $d gave $r" }
        }
    }

    @Test fun unknownDisplayRotation_givesNull_soTheCallerFallsBack() {
        assertNull(rotationForDisplay(90, -1))
        assertNull(rotationForDisplay(90, 7))
        assertNull(displayDegrees(-1))
    }

    @Test fun displayDegrees_mapsTheFourConstants() {
        assertEquals(listOf(0, 90, 180, 270), (0..3).map { displayDegrees(it) })
    }
}
