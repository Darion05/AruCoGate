// File: CircuitValidatorErrorTest.kt
package com.example.p8b_vhdl_backend

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CircuitValidatorErrorTest {

    private lateinit var validator: CircuitValidator
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeEach
    fun setUp() {
        validator = CircuitValidator()
    }

    @Test
    fun `test invalid entity name triggers VR-01 error`() {
        val invalidJson = """
        {
          "irVersion": 1, "entityName": "123_invalid_name",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}],
          "nodes": [],
          "edges": []
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(invalidJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-01" }, "Should trigger VR-01 for invalid identifier")
    }

    @Test
    fun `test duplicate node IDs trigger VR-02 error`() {
        val duplicateNodeJson = """
        {
          "irVersion": 1, "entityName": "valid_entity",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}, {"name": "out_z", "direction": "OUT", "width": 1}],
          "nodes": [
            {"id": "node_1", "type": "AND"},
            {"id": "node_1", "type": "OR"}
          ],
          "edges": []
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(duplicateNodeJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-02" }, "Should trigger VR-02 for duplicate node IDs")
    }

    @Test
    fun `test broken edge reference triggers VR-03 error`() {
        val brokenEdgeJson = """
        {
          "irVersion": 1, "entityName": "valid_entity",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}, {"name": "out_z", "direction": "OUT", "width": 1}],
          "nodes": [{"id": "node_1", "type": "AND"}],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:non_existent", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "sig1"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(brokenEdgeJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-03" }, "Should trigger VR-03 for non-existent source reference")
    }

    @Test
    fun `test floating input triggers VR-04 error`() {
        val floatingInputJson = """
        {
          "irVersion": 1, "entityName": "valid_entity",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}, {"name": "out_z", "direction": "OUT", "width": 1}],
          "nodes": [{"id": "node_1", "type": "AND"}],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "in_a"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(floatingInputJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-04" }, "Should trigger VR-04 for floating gate inputs")
    }

    @Test
    fun `test multi-driver contention triggers VR-05 error`() {
        val contentionJson = """
        {
          "irVersion": 1, "entityName": "valid_entity",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}, {"name": "in_b", "direction": "IN", "width": 1}, {"name": "out_z", "direction": "OUT", "width": 1}],
          "nodes": [
            {"id": "node_1", "type": "AND"},
            {"id": "node_2", "type": "OR"}
          ],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "sig1"},
            {"id": "e2", "sourceNodeId": "PORT:in_b", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "B", "signalName": "sig2"},
            {"id": "e3", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_2", "targetPort": "A", "signalName": "sig3"},
            {"id": "e4", "sourceNodeId": "PORT:in_b", "sourcePort": "out", "targetNodeId": "node_2", "targetPort": "B", "signalName": "sig4"},
            {"id": "e5", "sourceNodeId": "node_1", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"},
            {"id": "e6", "sourceNodeId": "node_2", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(contentionJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-05" }, "Should trigger VR-05 for multi-driver contention")
    }

    @Test
    fun `test combinational feedback loop triggers VR-07 error`() {
        val feedbackJson = """
        {
          "irVersion": 1, "entityName": "valid_entity",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}, {"name": "out_z", "direction": "OUT", "width": 1}],
          "nodes": [
            {"id": "node_1", "type": "AND"},
            {"id": "node_2", "type": "OR"}
          ],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "in_a"},
            {"id": "e2", "sourceNodeId": "node_1", "sourcePort": "Z", "targetNodeId": "node_2", "targetPort": "A", "signalName": "sig_loop"},
            {"id": "e3", "sourceNodeId": "node_2", "sourcePort": "Z", "targetNodeId": "node_1", "targetPort": "B", "signalName": "sig_loop"},
            {"id": "e4", "sourceNodeId": "node_2", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(feedbackJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-07" }, "Should trigger VR-07 for feedback loops")
    }

    @Test
    fun `test exceeding gate limit triggers VR-08 error`() {
        val tooManyGatesJson = """
        {
          "irVersion": 1, "entityName": "valid_entity",
          "ports": [{"name": "in_a", "direction": "IN", "width": 1}, {"name": "out_z", "direction": "OUT", "width": 1}],
          "nodes": [
            {"id": "n1", "type": "AND"}, {"id": "n2", "type": "AND"},
            {"id": "n3", "type": "AND"}, {"id": "n4", "type": "AND"},
            {"id": "n5", "type": "AND"}, {"id": "n6", "type": "AND"},
            {"id": "n7", "type": "AND"}, {"id": "n8", "type": "AND"},
            {"id": "n9", "type": "AND"}
          ],
          "edges": []
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(tooManyGatesJson)
        val exception = assertThrows<CircuitValidationException> {
            validator.validate(circuit)
        }

        assertTrue(exception.diagnostics.any { it.ruleId == "VR-08" }, "Should trigger VR-08 when exceeding 8 gates")
    }
}