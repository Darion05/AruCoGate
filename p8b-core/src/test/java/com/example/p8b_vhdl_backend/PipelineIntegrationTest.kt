package com.example.p8b_vhdl_backend

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PipelineIntegrationTest {

        @Test
        fun `test complete end to end backend pipeline with mock execution`(@TempDir tempDir: File) {
                val inputJson = """
        {
          "irVersion": 1, "entityName": "eco_pipeline_test",
          "ports": [
            {"name": "in_a", "direction": "IN", "width": 1},
            {"name": "in_b", "direction": "IN", "width": 1},
            {"name": "out_z", "direction": "OUT", "width": 1}
          ],
          "nodes": [
            {"id": "node_1", "type": "OR", "label": "OrGate1"}
          ],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "in_a"},
            {"id": "e2", "sourceNodeId": "PORT:in_b", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "B", "signalName": "in_b"},
            {"id": "e3", "sourceNodeId": "node_1", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"}
          ]
        }
        """.trimIndent()

                // 1. Decode JSON
                val json = Json { ignoreUnknownKeys = true }
                val circuit = json.decodeFromString<CircuitGraph>(inputJson)
                assertNotNull(circuit)

                // 2. Validate Circuit
                val validator = CircuitValidator()
                assertDoesNotThrow { validator.validate(circuit) }

                // 3. Generate VHDL
                val generator = VhdlGenerator()
                val vhdlCode = generator.generate(circuit)
                assertTrue(vhdlCode.isNotBlank())

                // 4. Export File directly
                val exportedFile = File(tempDir, "${circuit.entityName}.vhd")
                exportedFile.writeText(vhdlCode)
                assertTrue(exportedFile.exists())
                assertEquals("${circuit.entityName}.vhd", exportedFile.name)
        }
    @Test
    fun `test real json file from P8A`() {
        // 1. Read the JSON file from disk
        val jsonFile = File("src/test/resources/p8a_input.json")
        val jsonString = jsonFile.readText()

        // 2. Read it the way P8B reads IR files: this also checks the mandatory irVersion (SRS P8J-IF-01)
        val circuit = IrReader.read(jsonString)

        // 3. Validate (Throws CircuitValidationException if invalid)
        val validator = CircuitValidator()
        try {
            validator.validate(circuit)
        } catch (e: CircuitValidationException) {
            val errorMessages = e.diagnostics.joinToString("\n") { "${it.severity}:${it.message}" }
            fail<Unit>("Validation failed with errors:\n$errorMessages")
        }

        // 4. Generate VHDL
        val vhdlCode = VhdlGenerator().generate(circuit)

        // 5. Export to disk
        val exporter = HdlExporter("build/generated_vhdl")
        val exportedFile = exporter.exportVhdl(circuit.entityName, vhdlCode)

        assertTrue(exportedFile.exists(), "Exported .vhd file should exist on disk")
    }

    @Test
    fun `pipeline writes one file and its header names the exact source IR`(@TempDir tempDir: File) {
        val ir = """
        {"irVersion": 1, "entityName":"one_file","ports":[{"name":"in_a","direction":"IN","width":1},{"name":"in_b","direction":"IN","width":1},{"name":"out_z","direction":"OUT","width":1}],
         "nodes":[{"id":"node_1","type":"XOR"}],
         "edges":[{"id":"e1","sourceNodeId":"PORT:in_a","sourcePort":"out","targetNodeId":"node_1","targetPort":"A","signalName":"in_a"},
                  {"id":"e2","sourceNodeId":"PORT:in_b","sourcePort":"out","targetNodeId":"node_1","targetPort":"B","signalName":"in_b"},
                  {"id":"e3","sourceNodeId":"node_1","sourcePort":"Z","targetNodeId":"PORT:out_z","targetPort":"in","signalName":"out_z"}]}
        """.trimIndent()

        val result = VhdlPipelineOrchestrator(tempDir.absolutePath).processP8aInput(ir)

        assertTrue(result is SynthesisResult.Success, result.toString())
        result as SynthesisResult.Success
        assertEquals(listOf("one_file.vhd"), tempDir.list()!!.sorted())
        assertTrue(result.vhdlCode.contains("SHA-256 ${VhdlGenerator.sha256Hex(ir)}"))
        // The core no longer has a GHDL step at all (SRS P8B-PLT-03, P8B-MTN-03); this replaces the former
        // `assertNull(result.ghdlResult)`. No main source file of the core may start a process or name GHDL's runner.
        val mainSources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(mainSources.isNotEmpty())
        for (f in mainSources) {
            val text = f.readText()
            for (word in listOf("ProcessBuilder", "Runtime.getRuntime", "GhdlExecutor", "GhdlHarness")) {
                assertFalse(text.contains(word), "${f.name} mentions $word")
            }
        }
    }

    // TC-INT-06, steps 1 to 4 in order, through the P8B core with the single-AND reference IR
    // (SRS P8B-FR-04, P8B-FR-06, P8J-SEC-03, P8B-AVL-02).
    @Test
    fun `TC-INT-06 saving generated VHDL - numbered names, a failed save, then the next free name`(@TempDir tempDir: File) {
        val ir = File("../app/src/test/resources/ir/p8b_example_single_and.json").readText()
        val folder = File(tempDir, "out")
        val notAFolder = File(tempDir, "plain.txt").apply { writeText("ordinary file") }

        val s1 = VhdlPipelineOrchestrator(folder.path).processP8aInput(ir) as SynthesisResult.Success     // step 1
        assertEquals(File(folder, "p8a_test_circuit.vhd"), s1.generatedVhdlFile)
        val first = String(s1.generatedVhdlFile.readBytes(), Charsets.UTF_8)
        val s2 = VhdlPipelineOrchestrator(folder.path).processP8aInput(ir) as SynthesisResult.Success     // step 2
        assertEquals(File(folder, "p8a_test_circuit_2.vhd"), s2.generatedVhdlFile)
        assertTrue(s2.generatedVhdlFile.readText().contains("entity p8a_test_circuit is"))
        val s3 = VhdlPipelineOrchestrator(notAFolder.path).processP8aInput(ir)                            // step 3
        assertTrue(s3 is SynthesisResult.Failure, s3.toString())
        assertTrue((s3 as SynthesisResult.Failure).exception.message!!.contains(notAFolder.path))
        assertEquals("ordinary file", notAFolder.readText())
        val s4 = VhdlPipelineOrchestrator(folder.path).processP8aInput(ir) as SynthesisResult.Success     // step 4
        assertEquals(File(folder, "p8a_test_circuit_3.vhd"), s4.generatedVhdlFile)
        assertEquals(first, s1.generatedVhdlFile.readText())
        assertEquals(setOf("p8a_test_circuit.vhd", "p8a_test_circuit_2.vhd", "p8a_test_circuit_3.vhd"), folder.list()!!.toSet())
    }

    // SRS PR-05 / PR-06 benchmarking: the stage timer reports validation for accepted and rejected input, generation
    // and saving only for accepted input, and does not change the outcome.
    @Test
    fun `stage timer reports each stage once and leaves the outcome unchanged`(@TempDir tempDir: File) {
        val ir = """{"irVersion": 1, "entityName":"timed","ports":[{"name":"in_a","direction":"IN","width":1},{"name":"out_z","direction":"OUT","width":1}],
            "nodes":[{"id":"node_1","type":"NOT"}],
            "edges":[{"id":"e1","sourceNodeId":"PORT:in_a","sourcePort":"out","targetNodeId":"node_1","targetPort":"A","signalName":"in_a"},
                     {"id":"e2","sourceNodeId":"node_1","sourcePort":"Z","targetNodeId":"PORT:out_z","targetPort":"in","signalName":"out_z"}]}"""
        val seen = mutableListOf<Pair<VhdlPipelineOrchestrator.Stage, Long>>()
        val timed = VhdlPipelineOrchestrator(File(tempDir, "timed").path) { stage, nanos -> seen += stage to nanos }
        val plain = VhdlPipelineOrchestrator(File(tempDir, "plain").path)

        val a = timed.processP8aInput(ir) as SynthesisResult.Success
        val b = plain.processP8aInput(ir) as SynthesisResult.Success
        assertEquals(b.vhdlCode, a.vhdlCode)
        assertEquals(b.generatedVhdlFile.name, a.generatedVhdlFile.name)
        assertEquals(listOf(VhdlPipelineOrchestrator.Stage.VALIDATION, VhdlPipelineOrchestrator.Stage.GENERATION_AND_SAVE), seen.map { it.first })
        assertTrue(seen.all { it.second >= 0 })

        seen.clear()
        val bad = ir.replace("\"NOT\"", "\"XNOR\"")
        val r = timed.processP8aInput(bad)
        assertTrue(r is SynthesisResult.ValidationError, r.toString())
        assertEquals(plain.processP8aInput(bad), r)
        assertEquals(listOf(VhdlPipelineOrchestrator.Stage.VALIDATION), seen.map { it.first })
    }
}
