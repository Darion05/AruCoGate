package com.arucogate.compile

import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Runs the proposed G6 reference cases (TimingReferenceCases) on the phone and reports the P8B validation and
 * generation-and-save times (SRS PR-05, PR-06, section 3.2: "Measure Android times on the acceptance device").
 * It measures only: it passes whatever the times are, and fails only if a case's outcome is not the expected one.
 *
 * Run it from the repository folder on the PC, with the phone connected by USB (debugging on):
 *   gradlew installDebug installDebugAndroidTest
 *   adb shell am instrument -w -e class com.arucogate.compile.TimingBenchmarkTest com.arucogate.test/androidx.test.runner.AndroidJUnitRunner
 * Optional argument: `-e runs N` (default 20 runs per case). Do not use connectedDebugAndroidTest: it uninstalls the
 * app afterwards, which deletes the app's saved circuit and VHDL files.
 *
 * The report is printed by `am instrument` and saved in the app's private folder as files/g6_timing/<UTC time>.txt
 * (copy it with `adb exec-out run-as com.arucogate cat files/g6_timing/<name>.txt`).
 */
@RunWith(AndroidJUnit4::class)
class TimingBenchmarkTest {

    @Test
    fun measureReferenceCases() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runs = InstrumentationRegistry.getArguments().getString("runs")?.toIntOrNull()?.coerceAtLeast(1) ?: 20
        val stamp = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

        val work = File(context.filesDir, "g6_timing_work").apply { deleteRecursively(); mkdirs() }
        val results = try {
            TimingReferenceCases.all.map { measureCase(it, work, runs) }
        } finally {
            work.deleteRecursively()
        }

        @Suppress("DEPRECATION")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val conditions = listOf(
            "Time (UTC): $stamp",
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "App: ${context.packageName} $version, debuggable=$debuggable" +
                if (debuggable) " (a debug build usually runs slower than a release build, so these times are on the high side)" else "",
            "Runs per case: $runs, cases run one after another in the order listed, in one process; the first run of v01 " +
                "also includes loading the P8B code",
            "Each run saves into its own new, empty folder in the app's private storage, deleted after the run",
            "Validation = reading and checking the IR (P8B-FR-01, PR-03, VR rules); generation and save = generating the " +
                "VHDL and writing the .vhd file (P8B pipeline stage timer, VhdlPipelineOrchestrator.Stage)",
            "Not included: reading the IR file from storage, and the app screens",
        )
        val text = timingReport(results, conditions)

        val saved = File(File(context.filesDir, "g6_timing").apply { mkdirs() }, "$stamp.txt")
        saved.writeText(text)
        instrumentation.sendStatus(0, Bundle().apply {
            putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\n$text\nSaved on the phone as ${saved.path}\n")
        })
    }
}
