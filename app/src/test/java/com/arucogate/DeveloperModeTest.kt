package com.arucogate

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hidden developer mode: the state holder and the decision made for each press on the information icon.
 * The 5 s timer itself is a coroutine timeout in CaptureScreen (HOLD_MS); here the "5 seconds elapsed" event is
 * delivered by hand, so these tests check the decisions, not the real clock or a real touch screen.
 */
class DeveloperModeTest {

    private fun appDir(): File = listOf(".", "app").map(::File).first { File(it, "src/main/java").isDirectory }
    private fun src(name: String) = File(appDir(), "src/main/java/com/arucogate/$name").readText()

    @Test fun isOffByDefault() {
        assertFalse(DeveloperMode().enabled)
    }

    @Test fun theHoldIsFiveSeconds() {
        assertEquals(5_000L, DeveloperMode.HOLD_MS)
        assertTrue(src("CaptureScreen.kt").contains("withTimeoutOrNull(DeveloperMode.HOLD_MS)"))
    }

    @Test fun aShorterHoldDoesNotActivate_andIsATap() {
        val mode = DeveloperMode(); val hold = DeveloperHold(mode)
        hold.pressed()
        assertTrue("released before 5 s is a normal tap", hold.released())
        assertFalse(mode.enabled)
    }

    @Test fun aDraggedOffPressDoesNothing() {
        val mode = DeveloperMode(); val hold = DeveloperHold(mode)
        hold.pressed(); hold.cancelled()
        assertFalse(mode.enabled)
        assertNull("no hold was running", hold.holdElapsed())
    }

    @Test fun aFiveSecondHoldTogglesOnce_andItsReleaseIsNotATap() {
        val mode = DeveloperMode(); val hold = DeveloperHold(mode)
        hold.pressed()
        assertEquals(true, hold.holdElapsed())
        assertTrue(mode.enabled)
        assertFalse("the release after a toggle must not run the tap action", hold.released())
        assertTrue(mode.enabled)
    }

    @Test fun keepingHoldingDoesNotToggleAgain() {
        val mode = DeveloperMode(); val hold = DeveloperHold(mode)
        hold.pressed()
        hold.holdElapsed()
        assertNull(hold.holdElapsed()); assertNull(hold.holdElapsed())
        assertTrue(mode.enabled)
    }

    @Test fun repeatingTheGestureDisablesIt_andAgainEnablesIt() {
        val mode = DeveloperMode(); val hold = DeveloperHold(mode)
        repeat(2) { round ->
            hold.pressed(); hold.holdElapsed(); hold.released()
            assertEquals(round == 0, mode.enabled)
        }
        hold.pressed(); hold.holdElapsed(); hold.released()
        assertTrue(mode.enabled)
    }

    @Test fun aTapAfterAToggleIsStillATap() {
        val mode = DeveloperMode(); val hold = DeveloperHold(mode)
        hold.pressed(); hold.holdElapsed(); hold.released()
        hold.pressed()
        assertTrue(hold.released())
        assertTrue(mode.enabled)
    }

    @Test fun theNotificationText() {
        assertEquals("Developer mode enabled", DeveloperMode.toastText(true))
        assertEquals("Developer mode disabled", DeveloperMode.toastText(false))
    }

    @Test fun theModeIsNeverSaved() {
        for (f in listOf("DeveloperMode.kt", "CaptureScreen.kt")) {
            val t = src(f)
            assertFalse("$f saves state", t.contains("SharedPreferences") || t.contains("DataStore") || t.contains("rememberSaveable { mutableStateOf(DeveloperMode"))
        }
        assertFalse(src("DeveloperMode.kt").contains("rememberSaveable"))
    }

    @Test fun theControlsAndTheDiagnosticActionsAreTiedToTheMode() {
        val main = src("MainActivity.kt")
        // Hidden when disabled (a null callback hides the button), available when enabled.
        assertTrue(main.contains("val devEnabled = devMode.enabled"))
        assertEquals(2, Regex("onSaveDebug = if \\(devEnabled\\)").findAll(main).count())
        assertTrue(main.contains("onSaveTiming = if (devEnabled &&"))
        // The actions themselves refuse when disabled, even if a callback were still held by an old screen.
        assertTrue(main.substringAfter("fun saveDebug").substringBefore("savingDebug = true").contains("if (!devMode.enabled) return"))
        val export = src("DebugExport.kt")
        assertEquals("both writers go through debugRoot", 2, Regex("debugRoot\\(context\\)").findAll(export).count())
        assertTrue(export.substringAfter("private fun debugRoot").substringBefore("}").contains("check(DeveloperMode.instance.enabled)"))
        // Nothing is saved on its own: the writers are called only from the two button handlers.
        assertEquals(1, Regex("saveDebugBundle\\(").findAll(main).count())
        assertEquals(1, Regex("saveDebugTiming\\(").findAll(main).count())
    }

    @Test fun theInformationIconKeepsItsTapAction() {
        val screen = src("CaptureScreen.kt")
        // Whitespace-insensitive: a Windows checkout has CRLF line endings.
        assertTrue(Regex("if \\(hold\\.released\\(\\)\\) \\{\\s*showTips = true").containsMatchIn(screen))
        assertTrue(screen.contains("onClick(label = \"Show photo tips\") { showTips = true; true }"))
        assertTrue(screen.contains("contentDescription = \"Show photo tips\""))
    }
}
