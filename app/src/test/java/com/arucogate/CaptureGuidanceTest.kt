package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SRS P8A-UR-04: capture conditions CC-01 to CC-06 and the supported connection-line layout. */
class CaptureGuidanceTest {

    // ---- P8A-UR-04: capture conditions CC-01..CC-06 and the supported connection-line layout ----

    private val allTips get() = (CAPTURE_TIPS + LAYOUT_TIPS).joinToString("\n").lowercase()

    @Test fun guidance_stillCoversTheSixCaptureConditions() {
        assertEquals(6, CAPTURE_TIPS.size)
        for (word in listOf("light", "glare", "surface", "frame", "40 px", "steady")) assertTrue("missing '$word'", allTips.contains(word))
    }

    @Test fun guidance_explainsTheConnectionLineLayout() {
        for (word in listOf("touch", "cross", "separate", "branch", "tied inputs", "circuit output")) assertTrue("missing '$word' in: $allTips", allTips.contains(word))
    }

    @Test fun guidance_staysConcise() {
        assertEquals(2, LAYOUT_TIPS.size)
        assertTrue(LAYOUT_TIPS.all { it.length <= 90 })
    }
}
