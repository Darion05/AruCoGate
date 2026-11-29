package com.example.p8b_vhdl_backend.harness

import kotlin.system.exitProcess

/**
 * A stand-in for the GHDL executable, for TC-INT-08 inputs (e) and (f). It is started as a separate process
 * (`java -cp <test classpath> ...StandInGhdlKt <mode> <millis> <ghdl args>`), so the tests run on any OS.
 *  - `hang`: answers `--version`, then never finishes analysis;
 *  - `slow-analysis <millis>`: analysis takes that long and succeeds, then elaboration never finishes.
 */
fun main(args: Array<String>) {
    val mode = args[0]
    val millis = args[1].toLong()
    val ghdlArgs = args.drop(2)
    when {
        "--version" in ghdlArgs -> { println("GHDL stand-in ($mode)"); exitProcess(0) }
        mode == "slow-analysis" && "-a" in ghdlArgs -> { Thread.sleep(millis); println("analysed"); exitProcess(0) }
        else -> { Thread.sleep(Long.MAX_VALUE) }
    }
}
