package com.arucogate.compile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guard: GHDL never runs in the Android app (lecturer ruling L1, AGENTS.md safeguard 5), so no app source may refer to
 * the GHDL runner or start an operating-system process.
 *
 * The GHDL runner lives in the desktop-only module `p8b-harness`; the P8B core (`p8b-core`) has none and the app depends
 * on the core only, so no GHDL code is packaged (SRS P8B-PLT-03). The second test checks that dependency boundary.
 */
class NoGhdlInAppTest {

    private val forbidden = listOf("GhdlExecutor", "GhdlHarness", "ProcessBuilder", "Runtime.getRuntime().exec")

    // Gradle runs an Android module's unit tests from the module folder; an IDE runner may start in the project root.
    private fun sourceRoot(): File =
        listOf("src/main/java", "app/src/main/java").map(::File).firstOrNull { it.isDirectory }
            ?: throw AssertionError("app sources not found from ${File(".").canonicalPath}")

    @Test
    fun noAppSourceReferencesTheGhdlRunnerOrStartsAProcess() {
        val files = sourceRoot().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        // A scan that found nothing would pass for the wrong reason.
        assertTrue("scanned only ${files.size} source files under ${sourceRoot().path}", files.size >= 5)

        val hits = files.flatMap { f ->
            f.readLines().withIndex()
                .filter { (_, line) -> forbidden.any { line.contains(it) } }
                .map { "${f.name}:${it.index + 1}" }
        }
        assertEquals(emptyList<String>(), hits)
    }

    @Test
    fun theAppDependsOnTheP8bCoreButNotOnTheDesktopHarness() {
        val build = listOf("build.gradle.kts", "app/build.gradle.kts").map(::File).firstOrNull { it.isFile && it.readText().contains("com.android.application") }
            ?: throw AssertionError("app build file not found from ${File(".").canonicalPath}")
        val text = build.readText()
        assertTrue(text.contains("project(\":p8b-core\")"))
        assertTrue("the app must not depend on the desktop harness", !text.contains("p8b-harness"))
    }
}
