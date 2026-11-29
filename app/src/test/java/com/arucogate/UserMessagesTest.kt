package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SRS P8A-UR-05: every user-facing error says what failed and what to do. */
class UserMessagesTest {

    // ---- P8A-UR-05: every error says what failed and what to do ----

    @Test fun captureFailures_sayWhatFailedAndWhatToDo() {
        for (f in CaptureFailure.values()) {
            val p = captureFailureProblem(f)
            assertTrue("$f: message", p.message.isNotBlank() && p.message.endsWith("."))
            assertTrue("$f: next action", p.nextAction.length > 40 && p.nextAction.lowercase().contains("press the shutter"))
        }
        assertNotEquals(captureFailureProblem(CaptureFailure.NOT_TAKEN), captureFailureProblem(CaptureFailure.NOT_READABLE))
    }

    @Test fun saveFailure_isPlainAndTellsTheUserWhatToDo() {
        val m = saveFailureMessage("ENOSPC (No space left on device)")
        assertTrue(m.startsWith("The circuit file could not be saved"))
        assertTrue(m.contains("ENOSPC"))
        assertTrue(m.contains("press Confirm again"))
        assertTrue(!saveFailureMessage(null).contains("()") && saveFailureMessage(null).contains("press Confirm again"))
    }
}
