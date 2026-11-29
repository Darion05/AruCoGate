package com.example.p8b_vhdl_backend

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/**
 * The generated VHDL against the Group P8 HDL Artefact Convention (revision 0.3) and
 * lecturer ruling L7. Text checks only; analysis and elaboration with GHDL are in [GhdlGeneratedOutputTest].
 */
class VhdlGeneratorTest {

    private val generator = VhdlGenerator()
    private val json = Json { ignoreUnknownKeys = true }

    private fun circuit(text: String) = json.decodeFromString<CircuitGraph>(text)

    private fun port(n: String, d: String) = """{"name":"$n","direction":"$d","width":1}"""
    private fun node(i: String, t: String) = """{"id":"$i","type":"$t"}"""
    private fun edge(i: String, s: String, sp: String, t: String, tp: String, sig: String) =
        """{"id":"$i","sourceNodeId":"$s","sourcePort":"$sp","targetNodeId":"$t","targetPort":"$tp","signalName":"$sig"}"""

    private fun ir(entity: String, ports: List<String>, nodes: List<String>, edges: List<String>) =
        circuit("""{"irVersion": 1, "entityName":"$entity","ports":[${ports.joinToString(",")}],"nodes":[${nodes.joinToString(",")}],"edges":[${edges.joinToString(",")}]}""")

    private fun count(text: String, part: String) = text.windowed(part.length).count { it == part }

    /** Both pins of one gate fed by two inputs, its output to one output. */
    private fun singleGate(type: String) = ir(
        "demo", listOf(port("in_a", "IN"), port("in_b", "IN"), port("out_z", "OUT")), listOf(node("node_1", type)),
        listOf(
            edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"),
            edge("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
            edge("e3", "node_1", "Z", "PORT:out_z", "in", "out_z")
        )
    )

    @Test
    fun `test ECO-StR5-1 VHDL header library and structural formatting`() {
        val sampleJson = """
        {
          "irVersion": 1, "entityName": "eco_comb_logic",
          "ports": [
            {"name": "in_a", "direction": "IN", "width": 1},
            {"name": "in_b", "direction": "IN", "width": 1},
            {"name": "out_z", "direction": "OUT", "width": 1}
          ],
          "nodes": [
            {"id": "node_1", "type": "AND", "label": "And1"}
          ],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "in_a"},
            {"id": "e2", "sourceNodeId": "PORT:in_b", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "B", "signalName": "in_b"},
            {"id": "e3", "sourceNodeId": "node_1", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(sampleJson)
        val vhdlCode = generator.generate(circuit)
        // Verify IEEE Standard Libraries & Formatting
        assertTrue(vhdlCode.contains("library IEEE;"))
        assertTrue(vhdlCode.contains("use IEEE.STD_LOGIC_1164.ALL;"))
        assertTrue(vhdlCode.contains("entity eco_comb_logic is"))
        assertTrue(vhdlCode.contains("architecture structural of eco_comb_logic is"))
        assertTrue(vhdlCode.contains("end architecture structural;"))

        // Lecturer ruling L7 and convention rules 2 and 6: the gate is a direct entity instance of a definition that is in
        // the same file; no component declaration, no separate gate library.
        assertFalse(vhdlCode.contains("component"), vhdlCode)
        assertEquals(1, count(vhdlCode, "entity eco_comb_logic_and_gate is"), vhdlCode)
        assertTrue(vhdlCode.contains("node_1 : entity work.eco_comb_logic_and_gate"), vhdlCode)
        assertTrue(vhdlCode.contains("port map (A => in_a, B => in_b, Z => out_z);"), vhdlCode)
        assertFalse(vhdlCode.contains("primitives"))
        // The header names the design and says it was not verified with GHDL (rule 12).
        assertTrue(vhdlCode.contains("-- Design:       eco_comb_logic"))
        assertTrue(vhdlCode.contains("-- Design file:  eco_comb_logic.vhd"))
        assertTrue(vhdlCode.contains("Not verified with GHDL."))
        // The header names the approved convention revision, without a draft or approval caveat.
        assertTrue(vhdlCode.contains("-- Convention:   Group P8 HDL Artefact Convention, revision 0.3\n"))
        assertTrue(vhdlCode.contains("reference not supplied"))
    }

    @Test
    fun `the same circuit always gives identical text`() {
        val c = singleGate("NAND")
        assertEquals(generator.generate(c), VhdlGenerator().generate(c))
        assertEquals(generator.generate(c, "abc"), VhdlGenerator().generate(c, "abc"))
    }

    @Test
    fun `the exact source IR is referenced by its SHA-256`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", VhdlGenerator.sha256Hex("abc"))
        val text = generator.generate(singleGate("AND"), VhdlGenerator.sha256Hex("abc"))
        assertTrue(text.contains("SHA-256 ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), text)
        assertFalse(text.contains("reference not supplied"))
    }

    @Test
    fun `every gate type is defined once with its own operator`() {
        val operators = mapOf(
            "AND" to "Z <= A and B;", "OR" to "Z <= A or B;", "NAND" to "Z <= A nand B;",
            "NOR" to "Z <= A nor B;", "XOR" to "Z <= A xor B;"
        )
        for ((type, line) in operators) {
            val text = generator.generate(singleGate(type))
            assertEquals(1, count(text, "entity demo_${type.lowercase()}_gate is"), "$type\n$text")
            assertTrue(text.contains("port (A, B : in STD_LOGIC; Z : out STD_LOGIC);"), "$type\n$text")
            assertTrue(text.contains(line), "$type\n$text")
        }
        val not = ir(
            "demo", listOf(port("in_a", "IN"), port("out_z", "OUT")), listOf(node("node_1", "NOT")),
            listOf(edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), edge("e2", "node_1", "Z", "PORT:out_z", "in", "out_z"))
        )
        val text = generator.generate(not)
        assertTrue(text.contains("port (A : in STD_LOGIC; Z : out STD_LOGIC);"), text)
        assertTrue(text.contains("Z <= not A;"), text)
        assertTrue(text.contains("port map (A => in_a, Z => out_z);"), text)
    }

    @Test
    fun `three gates of one type give one definition and three instances`() {
        val c = ir(
            "tri", listOf(port("a", "IN"), port("b", "IN"), port("c", "IN"), port("d", "IN"), port("z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "AND"), node("node_3", "AND")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "PORT:c", "out", "node_2", "A", "c"), edge("e4", "PORT:d", "out", "node_2", "B", "d"),
                edge("e5", "node_1", "Z", "node_3", "A", "sig_1"), edge("e6", "node_2", "Z", "node_3", "B", "sig_2"),
                edge("e7", "node_3", "Z", "PORT:z", "in", "z")
            )
        )
        val text = generator.generate(c)
        assertEquals(1, count(text, "entity tri_and_gate is"), text)
        assertEquals(3, count(text, "entity work.tri_and_gate"), text)
        assertTrue(text.contains("signal sig_1 : STD_LOGIC;") && text.contains("signal sig_2 : STD_LOGIC;"), text)
        assertTrue(text.contains("port map (A => sig_1, B => sig_2, Z => z);"), text)
    }

    @Test
    fun `the convention worked example is reproduced`() {
        // Rule 9: an AND output (carry) feeds both XOR pins and a circuit output.
        val c = ir(
            "demo", listOf(port("in_a", "IN"), port("in_b", "IN"), port("parity", "OUT"), port("out_z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "XOR")),
            listOf(
                edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), edge("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
                edge("e3", "node_1", "Z", "node_2", "A", "carry"), edge("e4", "node_1", "Z", "node_2", "B", "carry"),
                edge("e5", "node_2", "Z", "PORT:parity", "in", "parity"), edge("e6", "node_1", "Z", "PORT:out_z", "in", "out_z")
            )
        )
        val text = generator.generate(c)
        val body = text.substringAfter("architecture structural of demo is\n")
            .substringBefore("end architecture structural;").trimEnd().lines()
        assertEquals(
            listOf(
                "    signal carry : STD_LOGIC;",
                "begin",
                "    node_1 : entity work.demo_and_gate",
                "        port map (A => in_a, B => in_b, Z => carry);",
                "    node_2 : entity work.demo_xor_gate",
                "        port map (A => carry, B => carry, Z => parity);",
                "    out_z <= carry;"
            ),
            body
        )
    }

    @Test
    fun `one gate output feeding several gates is mapped once to one signal`() {
        val c = ir(
            "fan", listOf(port("a", "IN"), port("b", "IN"), port("y", "OUT"), port("z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "NOT"), node("node_3", "NOT")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "node_1", "Z", "node_2", "A", "sig_1"), edge("e4", "node_1", "Z", "node_3", "A", "sig_1"),
                edge("e5", "node_2", "Z", "PORT:y", "in", "y"), edge("e6", "node_3", "Z", "PORT:z", "in", "z")
            )
        )
        val text = generator.generate(c)
        assertEquals(1, count(text, "signal sig_1 : STD_LOGIC;"), text)
        assertTrue(text.contains("port map (A => a, B => b, Z => sig_1);"), text)   // the driver is mapped exactly once
        assertEquals(2, count(text, "A => sig_1"), text)                              // both receivers use that signal
    }

    @Test
    fun `a gate feeding only circuit outputs is mapped straight to them`() {
        val c = ir(
            "two", listOf(port("a", "IN"), port("b", "IN"), port("y", "OUT"), port("z", "OUT")), listOf(node("node_1", "NOR")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "node_1", "Z", "PORT:y", "in", "y"), edge("e4", "node_1", "Z", "PORT:z", "in", "z")
            )
        )
        val text = generator.generate(c)
        assertFalse(text.contains("signal "), text)
        assertTrue(text.contains("port map (A => a, B => b, Z => y);"), text)
        assertTrue(text.contains("    z <= y;"), text)
    }

    @Test
    fun `a circuit input wired straight to a circuit output is a direct assignment`() {
        val c = ir(
            "pass", listOf(port("a", "IN"), port("b", "IN"), port("z", "OUT"), port("p", "OUT")), listOf(node("node_1", "AND")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "node_1", "Z", "PORT:z", "in", "z"), edge("e4", "PORT:a", "out", "PORT:p", "in", "p")
            )
        )
        assertTrue(generator.generate(c).contains("    p <= a;"))
    }

    // ---- self-check (convention rule 10, last paragraph): refuse to write something wrong ----

    private fun assertRefused(c: CircuitGraph, part: String) {
        val e = assertThrows(IllegalStateException::class.java) { generator.generate(c) }
        assertTrue(e.message!!.startsWith("Generator self-check failed:"), e.message)
        assertTrue(e.message!!.contains(part), e.message)
    }

    @Test
    fun `a wrong pin name is refused`() {
        val c = singleGate("AND").let { it.copy(edges = it.edges.map { e -> if (e.id == "e2") e.copy(targetPort = "C") else e }) }
        assertRefused(c, "no input pin 'C'")
    }

    @Test
    fun `a gate pin mapped twice or not at all is refused`() {
        val twice = singleGate("AND").let { it.copy(edges = it.edges.map { e -> if (e.id == "e2") e.copy(targetPort = "A") else e }) }
        assertRefused(twice, "pin A of node_1 is mapped 2 times")
        val never = singleGate("AND").let { it.copy(edges = it.edges.filter { e -> e.id != "e2" }) }
        assertRefused(never, "pin B of node_1 is mapped 0 times")
    }

    @Test
    fun `names that differ only in letter case are refused`() {
        val c = ir(
            "clash", listOf(port("in_a", "IN"), port("IN_A", "IN"), port("out_z", "OUT")), listOf(node("node_1", "AND")),
            listOf(
                edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), edge("e2", "PORT:IN_A", "out", "node_1", "B", "IN_A"),
                edge("e3", "node_1", "Z", "PORT:out_z", "in", "out_z")
            )
        )
        assertRefused(c, "used more than once")
    }

    @Test
    fun `a port width other than one, no ports, or a missing signal name is refused`() {
        assertRefused(singleGate("AND").let { it.copy(ports = it.ports.map { p -> if (p.name == "in_a") p.copy(width = 2) else p }) }, "unsupported width 2")
        assertRefused(singleGate("AND").copy(ports = emptyList()), "no ports")
        val chain = ir(
            "chain", listOf(port("a", "IN"), port("b", "IN"), port("z", "OUT")), listOf(node("node_1", "AND"), node("node_2", "NOT")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "node_1", "Z", "node_2", "A", " "), edge("e4", "node_2", "Z", "PORT:z", "in", "z")
            )
        )
        assertRefused(chain, "has no signal name")
    }
}
