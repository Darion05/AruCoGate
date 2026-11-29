package com.arucogate.compile

import com.arucogate.extractCircuit
import com.arucogate.sampleCircuit
import com.arucogate.frame
import com.arucogate.toIrJson
import com.arucogate.turned
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The same circuit photographed with the board turned 0, 90, 180 and 270 degrees must give the same generated VHDL,
 * so the entity's port interface does not depend on how the phone or the sheet was held. The IR goes through the real
 * P8B core (the gateway), as in IrSeamTest. The VHDL is generated, not verified by an HDL tool.
 */
class OrientationVhdlTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun vhdlFor(deg: Double): String {
        val (blocks, segs) = sampleCircuit()
        val graph = extractCircuit(turned(frame(blocks, segs), deg))
        val outcome = P8bVhdlCompiler(tmp.newFolder("vhdl_$deg")).compile(toIrJson(graph, "orientation_test"))
        assertTrue("rotated $deg: expected Generated but was $outcome", outcome is CompileOutcome.Generated)
        return (outcome as CompileOutcome.Generated).vhdlText
    }

    @Test
    fun generatedVhdl_isIdentical_at0_90_180_270_degrees() {
        val expected = vhdlFor(0.0)
        assertTrue("entity has the expected ports", expected.contains("in_a") && expected.contains("in_e") && expected.contains("out_z"))
        for (deg in listOf(90.0, 180.0, 270.0, 37.0)) assertEquals("VHDL rotated by $deg degrees", expected, vhdlFor(deg))
    }
}
