package com.arucogate.compile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guard: the debug export (the "Save debug files" and "Save timing report" buttons and the live-frame snapshot) exists only
 * while developer mode is on, in every build type. The button is shown only when its callback is not null, the callback is
 * given only when developer mode is on, the analyzer copies frames only when told to, the writer refuses to run when the
 * mode is off, and the release build is still not debuggable. This reads the sources; it does not run the app.
 */
class DebugGatingTest {

    private fun appDir(): File = listOf(".", "app").map(::File).first { File(it, "src/main/java").isDirectory }
    private fun src(name: String) = File(appDir(), "src/main/java/com/arucogate/$name").also { assertTrue("${it.path} missing", it.isFile) }.readText()

    @Test fun theDebugButtonCallbackIsOnlyGivenInDeveloperMode() {
        val main = src("MainActivity.kt")
        val gives = Regex("onSaveDebug = ").findAll(main).count()
        val guarded = Regex("onSaveDebug = if \\(devEnabled\\)").findAll(main).count()
        assertTrue("MainActivity gives onSaveDebug $gives times", gives >= 2)
        assertEquals("every onSaveDebug must be guarded by developer mode", gives, guarded)
        assertTrue(main.contains("val devEnabled = devMode.enabled"))
        assertTrue("saveDebug itself must refuse when the mode is off", main.substringAfter("fun saveDebug").substringBefore("savingDebug = true").contains("if (!devMode.enabled) return"))
    }

    @Test fun theButtonIsOnlyShownWhenTheCallbackIsNotNull() {
        val review = src("ReviewScreen.kt")
        assertTrue(review.contains("onSaveDebug: (() -> Unit)? = null"))
        assertTrue(review.contains("if (onSaveDebug != null"))
    }

    @Test fun theAnalyzerOnlyKeepsFramesWhenTold_andIsOnlyToldInDeveloperMode() {
        assertTrue(src("ArucoAnalyzer.kt").contains("private val keepSnapshot: Boolean = false"))
        assertTrue(src("MainActivity.kt").contains("ArucoAnalyzer(keepSnapshot = devMode.enabled"))
    }

    @Test fun theBuildTypeNoLongerDecidesWhetherDiagnosticsWork() {
        assertFalse(src("DebugExport.kt").contains("FLAG_DEBUGGABLE"))
        assertFalse(src("MainActivity.kt").contains("isDebuggable"))
    }

    @Test fun nothingElseWritesTheDump() {
        val callers = File(appDir(), "src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "DebugExport.kt" && it.readText().contains("saveDebugBundle(") }.map { it.name }.toList()
        assertEquals(listOf("MainActivity.kt"), callers)
    }

    @Test fun timingCaptureAndResultExportRequireDeveloperMode() {
        val main = src("MainActivity.kt")
        val export = src("DebugExport.kt")
        assertTrue(main.contains("timing = if (devMode.enabled) DebugCaptureTiming() else null"))
        assertEquals(1, Regex("onSaveTiming = ").findAll(main).count())
        assertTrue(main.contains("onSaveTiming = if (devEnabled"))
        assertTrue(export.contains("check(DeveloperMode.instance.enabled)"))
        assertTrue(export.substringAfter("fun saveDebugTiming").substringBefore("fun saveDebugBundle").contains("debugRoot(context)"))
    }

    @Test fun theReleaseBuildAndTheManifestDoNotTurnDebuggingOn() {
        val manifest = File(appDir(), "src/main/AndroidManifest.xml").readText()
        assertFalse("manifest sets android:debuggable", manifest.contains("android:debuggable"))
        val gradle = File(appDir(), "build.gradle.kts").readText()
        val release = gradle.substringAfter("release {").substringBefore("\n        }")
        assertTrue("release block not found", release.isNotBlank())
        assertFalse("release is debuggable:\n$release", release.contains("isDebuggable = true") || release.contains("debuggable = true"))
    }
}
