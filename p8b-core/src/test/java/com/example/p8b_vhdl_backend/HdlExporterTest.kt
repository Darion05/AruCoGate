package com.example.p8b_vhdl_backend

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class HdlExporterTest {

    @Test
    fun `test exportVhdl writes valid file to build generated_vhdl directory`(@TempDir tempDir: File) {
        // Construct CircuitGraph using data models matching CircuitIR.kt
        val circuit = CircuitGraph(
            entityName = "eco_comb_logic",
            ports = listOf(
                Port(name = "in_a", direction = PortDirection.IN, width = 1),
                Port(name = "in_b", direction = PortDirection.IN, width = 1),
                Port(name = "out_z", direction = PortDirection.OUT, width = 1)
            ),
            nodes = listOf(
                Node(id = "node_1", type = NodeType.AND)
            ),
            edges = listOf(
                Edge(id = "edge_1", sourceNodeId = "in_a", sourcePort = "out", targetNodeId = "node_1", targetPort = "A", signalName = "in_a"),
                Edge(id = "edge_2", sourceNodeId = "in_b", sourcePort = "out", targetNodeId = "node_1", targetPort = "B", signalName = "in_b"),
                Edge(id = "edge_3", sourceNodeId = "node_1", sourcePort = "Z", targetNodeId = "out_z", targetPort = "in", signalName = "out_z")
            )
        )

        val vhdlCode = VhdlGenerator().generate(circuit)

        // An empty folder of its own: files are never overwritten now (SRS P8B-FR-04), so a file left in the shared
        // build/generated_vhdl folder by an earlier run would correctly push this one to eco_comb_logic_2.vhd.
        val exporter = HdlExporter(File(tempDir, "build/generated_vhdl").path)
        val exportedFile = exporter.exportVhdl(circuit.entityName, vhdlCode)

        // Assertions
        assertTrue(exportedFile.exists(), "Exported .vhd file should exist on disk")
        assertEquals("eco_comb_logic.vhd", exportedFile.name)

        val fileContent = exportedFile.readText()
        assertTrue(fileContent.contains("entity eco_comb_logic is"))
        assertTrue(fileContent.contains("architecture structural of eco_comb_logic is"))
    }

    @Test
    fun `the design is one self-contained file, so nothing else is written`(@TempDir tempDir: File) {
        val exported = HdlExporter(tempDir.absolutePath).exportVhdl("only_one", "-- design\n")

        assertEquals(listOf("only_one.vhd"), tempDir.list()!!.sorted())
        assertEquals("-- design\n", exported.readText())
    }

    // TC-INT-06 (SRS P8B-FR-04, P8B-FR-06, P8J-SEC-03, P8B-AVL-02)
    @Test
    fun `an existing file is never overwritten - the next free numbered name is used, gaps first`(@TempDir tempDir: File) {
        val out = File(tempDir, "out")                                      // absent: created on first save
        val first = HdlExporter(out.path).exportVhdl("adder", "-- one\n")
        assertEquals("adder.vhd", first.name)
        val second = HdlExporter(out.path).exportVhdl("adder", "-- two\n")
        assertEquals("adder_2.vhd", second.name)
        File(out, "adder_4.vhd").writeText("-- four\n")                    // a gap at 3
        val third = HdlExporter(out.path).exportVhdl("adder", "-- three\n")
        assertEquals("adder_3.vhd", third.name)
        assertEquals("adder_5.vhd", HdlExporter(out.path).exportVhdl("adder", "-- five\n").name)
        assertEquals("-- one\n", first.readText())
        assertEquals("-- two\n", second.readText())
        assertEquals("-- four\n", File(out, "adder_4.vhd").readText())
    }

    @Test
    fun `an output path that is a file fails with a message naming the path and changes nothing`(@TempDir tempDir: File) {
        val notAFolder = File(tempDir, "plain.txt").apply { writeText("keep") }
        val e = assertThrows(IOException::class.java) { HdlExporter(notAFolder.path).exportVhdl("adder", "-- x\n") }
        assertTrue(e.message!!.contains(notAFolder.path), e.message)
        assertEquals("keep", notAFolder.readText())
    }

    @Test
    fun `the file is UTF-8 and the entity inside a numbered file keeps its name`(@TempDir tempDir: File) {
        val circuit = CircuitGraph(
            "adder", listOf(Port("a", PortDirection.IN), Port("z", PortDirection.OUT)), listOf(Node("node_1", NodeType.NOT)),
            listOf(Edge("e1", "PORT:a", "out", "node_1", "A", "a"), Edge("e2", "node_1", "Z", "PORT:z", "in", "z"))
        )
        val vhdl = VhdlGenerator().generate(circuit) + "-- \u00e9\n"
        HdlExporter(tempDir.path).exportVhdl("adder", vhdl)
        val numbered = HdlExporter(tempDir.path).exportVhdl("adder", vhdl)
        assertEquals("adder_2.vhd", numbered.name)
        assertTrue(String(numbered.readBytes(), Charsets.UTF_8).contains("entity adder is"))
        assertTrue(numbered.readBytes().toList().containsAll(listOf(0xC3.toByte(), 0xA9.toByte())))
    }
}
