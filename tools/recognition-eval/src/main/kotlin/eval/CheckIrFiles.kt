package eval

import com.arucogate.assertIrV1
import java.io.File
import kotlin.system.exitProcess

/**
 * Checks IR JSON files with P8A's own Circuit Graph IR v1 checker (`assertIrV1`, app/src/test/.../TestBoard.kt): root fields and
 * their order, `irVersion` 1, port and node and edge identifier forms (`node_1`..., `edge_1`...), terminals, one signal name per net.
 * It is the strict, writer-side reading of IR specification sections 3 to 5. No P8B code is used.
 *
 * Usage: gradle checkIr --args="<file.json> <file.json> ..."   (prints PASS or FAIL with the reason per file; exit 1 if any FAIL)
 */
fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "usage: <ir.json>..." }
    var failed = 0
    for (a in args) {
        val f = File(a)
        val verdict = try { assertIrV1(f.readText(Charsets.UTF_8)); "PASS" } catch (e: Throwable) { failed++; "FAIL (${e.message})" }
        println("$verdict  ${f.name}")
    }
    exitProcess(if (failed == 0) 0 else 1)
}
