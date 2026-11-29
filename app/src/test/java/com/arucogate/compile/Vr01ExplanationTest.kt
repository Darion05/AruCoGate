package com.arucogate.compile

import org.junit.Assert.assertTrue
import org.junit.Test

/** The result screen's reading of a VR-01 finding must tell the user how to fix a name clash (SRS P8A-UR-05, P8J-FR-02). */
class Vr01ExplanationTest {
    @Test fun vr01_explainsThatTheNameMustAlsoDifferFromTheInputAndOutputNames() {
        val e = explain(CompileDiagnostic(CompileSeverity.ERROR, "VR-01", "in_a", "Entity name 'in_a' is also the name of the circuit port 'in_a'."))
        assertTrue(e.nextAction, e.nextAction.contains("different from the circuit's input and output names"))
        assertTrue(e.nextAction.contains("in_a"))
    }
}
