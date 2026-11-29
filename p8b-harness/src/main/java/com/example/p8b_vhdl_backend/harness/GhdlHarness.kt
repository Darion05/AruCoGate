package com.example.p8b_vhdl_backend.harness

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** One GHDL command as run by the harness. [exitCode] is null when the command did not finish or could not start. */
data class GhdlStep(
    val command: List<String>,
    val exitCode: Int?,
    val output: String,
    val timedOut: Boolean = false
)

/** One verification record (SRS P8B-FR-05, P8B-IF-03). Written once to [recordFile] and never changed (P8B-DAT-02). */
data class VerificationRecord(
    val vhdlFile: File,
    val fileSha256: String?,
    val sourceIr: String?,
    val topEntity: String?,
    val ghdlVersion: String?,
    val steps: List<GhdlStep>,
    val passed: Boolean,
    val diagnostic: String,
    val startedAt: Date,
    val elapsedMillis: Long,
    val recordFile: File
)

/**
 * The desktop GHDL verification harness (SDD section 6.6, HDL convention rule 14).
 *
 * For each VHDL file it:
 *  1. copies the file into a new, empty work folder of its own, so files never affect each other and nothing next to
 *     the original is analysed, changed or deleted (SRS P8J-SEC-03);
 *  2. runs `ghdl -a --std=08 <file>` and, only if that succeeds, `ghdl -e --std=08 <top entity>`, within ONE time
 *     budget per file ([timeLimitMillis], 5 s by default, SRS PR-07): elaboration only gets what analysis left over
 *     (P8B-PLT-04). On timeout GHDL is stopped and the check fails;
 *  3. writes one new record per run into [recordsDir]: the file and its SHA-256, the source IR named in the file's
 *     header (if any), the top entity, the GHDL version, every command with its exit code and output, the overall
 *     result and the time. An existing record is never overwritten (P8B-DAT-02);
 *  4. treats a missing GHDL executable, a GHDL error exit or a timeout as a failed check, and carries on (P8B-FR-06).
 *
 * The top entity is the one named in the generated header (`-- Design:`), otherwise the last entity in the file; so
 * `adder_2.vhd` is analysed as a file and `adder` is elaborated (convention rule 14). A pass means GHDL could analyse
 * and elaborate the design; it does not check the circuit's logic.
 */
class GhdlHarness(
    private val ghdlCommand: List<String> = listOf("ghdl"),
    private val recordsDir: File = File("verification-records"),
    private val workRoot: File = File(System.getProperty("java.io.tmpdir"), "p8b-ghdl-work"),
    private val timeLimitMillis: Long = DEFAULT_TIME_LIMIT_MILLIS
) {

    fun verify(vhdlFile: File): VerificationRecord {
        val startedAt = Date()
        val startNanos = System.nanoTime()
        val steps = mutableListOf<GhdlStep>()
        var version: String? = null
        var entity: String? = null
        var sha: String? = null
        var sourceIr: String? = null

        val (passed, diagnostic) = run {
            if (!vhdlFile.isFile) return@run false to "VHDL file does not exist: ${vhdlFile.path}"
            val bytes = vhdlFile.readBytes()
            sha = sha256(bytes)
            val text = String(bytes, Charsets.UTF_8)
            sourceIr = Regex("""(?m)^--\s*Source IR:\s*(.+)$""").find(text)?.groupValues?.get(1)?.trim()
            entity = topEntity(text) ?: return@run false to "No entity declaration found in ${vhdlFile.name}."

            val versionStep = exec(ghdlCommand + "--version", null, VERSION_TIMEOUT_MILLIS)
            if (versionStep.exitCode == null && !versionStep.timedOut)
                return@run false to "GHDL executable not found or could not be started (${ghdlCommand.joinToString(" ")}): ${versionStep.output}"
            version = versionStep.output.lineSequence().firstOrNull()?.trim()

            val workDir = newWorkDir()
            val copy = File(workDir, vhdlFile.name)
            vhdlFile.copyTo(copy)

            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeLimitMillis)
            val analyse = exec(ghdlCommand + listOf("-a", "--std=08", "--workdir=${workDir.path}", copy.path), workDir, remaining(deadline))
            steps += analyse
            when {
                analyse.timedOut -> return@run false to "Timeout: analysis did not finish within the ${seconds()} s limit for this file; GHDL was stopped."
                analyse.exitCode == null -> return@run false to "GHDL could not be started for analysis: ${analyse.output}"
                analyse.exitCode != 0 -> return@run false to "Analysis failed (exit code ${analyse.exitCode}); elaboration was not run."
            }
            val elaborate = exec(ghdlCommand + listOf("-e", "--std=08", "--workdir=${workDir.path}", entity!!), workDir, remaining(deadline))
            steps += elaborate
            when {
                elaborate.timedOut -> false to "Timeout: analysis and elaboration together did not finish within the ${seconds()} s limit for this file; GHDL was stopped."
                elaborate.exitCode == null -> false to "GHDL could not be started for elaboration: ${elaborate.output}"
                elaborate.exitCode != 0 -> false to "Elaboration of entity '$entity' failed (exit code ${elaborate.exitCode})."
                else -> true to "Analysis and elaboration succeeded (VHDL-2008). This does not check the circuit's logic."
            }
        }

        val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
        val record = VerificationRecord(vhdlFile, sha, sourceIr, entity, version, steps, passed, diagnostic, startedAt, elapsed, File(""))
        return record.copy(recordFile = writeRecord(record))
    }

    private fun remaining(deadline: Long) = maxOf(0L, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))

    private fun seconds() = String.format(Locale.US, "%.1f", timeLimitMillis / 1000.0)

    private fun newWorkDir(): File {
        workRoot.mkdirs()
        while (true) {
            val dir = File(workRoot, "run-${System.nanoTime()}")
            if (dir.mkdir()) return dir
        }
    }

    /** Runs one command, stopping it when [timeoutMillis] runs out. Output (stdout and stderr) is captured. */
    private fun exec(command: List<String>, dir: File?, timeoutMillis: Long): GhdlStep {
        val process = try {
            ProcessBuilder(command).apply { if (dir != null) directory(dir) }.redirectErrorStream(true).start()
        } catch (e: IOException) {
            return GhdlStep(command, null, e.message ?: e.javaClass.simpleName)
        }
        val output = StringBuilder()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { synchronized(output) { output.appendLine(it) } }
            } catch (_: IOException) {
            }
        }.apply { isDaemon = true; start() }
        val finished = timeoutMillis > 0 && process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            process.waitFor(2, TimeUnit.SECONDS)
        }
        reader.join(1000)
        val text = synchronized(output) { output.toString() }
        return if (finished) GhdlStep(command, process.exitValue(), text) else GhdlStep(command, null, text, timedOut = true)
    }

    private fun writeRecord(r: VerificationRecord): File {
        recordsDir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd'T'HHmmss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val base = "${stamp.format(r.startedAt)}_${r.vhdlFile.name}"
        var n = 1
        while (true) {
            val file = File(recordsDir, if (n == 1) "$base.txt" else "${base}_$n.txt")
            if (file.createNewFile()) {
                file.writeText(render(r, stamp.format(r.startedAt)), Charsets.UTF_8)
                return file
            }
            n++
        }
    }

    private fun render(r: VerificationRecord, time: String) = buildString {
        appendLine("P8B GHDL verification record")
        appendLine("Time (UTC):       $time")
        appendLine("File:             ${r.vhdlFile.path}")
        appendLine("File SHA-256:     ${r.fileSha256 ?: "unknown"}")
        appendLine("Source IR:        ${r.sourceIr ?: "not stated in the file"}")
        appendLine("Top entity:       ${r.topEntity ?: "unknown"}")
        appendLine("GHDL:             ${ghdlCommand.joinToString(" ")}")
        appendLine("GHDL version:     ${r.ghdlVersion ?: "unknown"}")
        appendLine("Time limit:       ${seconds()} s for analysis and elaboration together")
        appendLine("Elapsed:          ${r.elapsedMillis} ms")
        appendLine("Result:           ${if (r.passed) "PASS" else "FAIL"}")
        appendLine("Diagnostic:       ${r.diagnostic}")
        r.steps.forEachIndexed { i, s ->
            appendLine()
            appendLine("Command ${i + 1}:        ${s.command.joinToString(" ")}")
            appendLine("Exit code:        ${s.exitCode ?: if (s.timedOut) "none (stopped at the time limit)" else "none (could not start)"}")
            appendLine("Output:")
            appendLine(s.output.trimEnd().ifEmpty { "(none)" })
        }
    }

    companion object {
        /** SRS PR-07: five seconds per file for analysis and elaboration together. */
        const val DEFAULT_TIME_LIMIT_MILLIS = 5000L
        private const val VERSION_TIMEOUT_MILLIS = 10_000L

        /** The top entity: the `-- Design:` header line of a generated file, otherwise the last entity declared. */
        fun topEntity(vhdl: String): String? =
            Regex("""(?m)^--\s*Design:\s*([A-Za-z][A-Za-z0-9_]*)\s*$""").find(vhdl)?.groupValues?.get(1)
                ?: Regex("""(?im)^\s*entity\s+([A-Za-z][A-Za-z0-9_]*)\s+is\b""").findAll(vhdl).lastOrNull()?.groupValues?.get(1)

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
