package com.example.p8b_vhdl_backend

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CircuitValidatorTest {

    private lateinit var validator: CircuitValidator
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeEach
    fun setUp() {
        validator = CircuitValidator()
    }

    @Test
    fun `test valid circuit graph passes validation`() {
        val validJson = """
        {
          "irVersion": 1, "entityName": "valid_and_gate",
          "ports": [
            {"name": "in_a", "direction": "IN", "width": 1},
            {"name": "in_b", "direction": "IN", "width": 1},
            {"name": "out_z", "direction": "OUT", "width": 1}
          ],
          "nodes": [
            {"id": "node_1", "type": "AND", "label": "AndGate1"}
          ],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "in_a"},
            {"id": "e2", "sourceNodeId": "PORT:in_b", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "B", "signalName": "in_b"},
            {"id": "e3", "sourceNodeId": "node_1", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(validJson)
        assertDoesNotThrow { validator.validate(circuit) }
    }

    @Test
    fun `test floating pin input reports error`() {
        val floatingPinJson = """
        {
          "irVersion": 1, "entityName": "floating_pin_circuit",
          "ports": [
            {"name": "in_a", "direction": "IN", "width": 1},
            {"name": "out_z", "direction": "OUT", "width": 1}
          ],
          "nodes": [
            {"id": "node_1", "type": "AND", "label": "AndGate1"}
          ],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_1", "targetPort": "A", "signalName": "in_a"},
            {"id": "e3", "sourceNodeId": "node_1", "sourcePort": "Z", "targetNodeId": "PORT:out_z", "targetPort": "in", "signalName": "out_z"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(floatingPinJson)
        val exception = assertThrows<Exception> {
            validator.validate(circuit)
        }
        assertNotNull(exception.message)
    }

    @Test
    fun `test non existent target ID reports error`() {
        val brokenEdgeJson = """
        {
          "irVersion": 1, "entityName": "broken_edge_circuit",
          "ports": [
            {"name": "in_a", "direction": "IN", "width": 1},
            {"name": "out_z", "direction": "OUT", "width": 1}
          ],
          "nodes": [],
          "edges": [
            {"id": "e1", "sourceNodeId": "PORT:in_a", "sourcePort": "out", "targetNodeId": "node_99", "targetPort": "A", "signalName": "in_a"}
          ]
        }
        """.trimIndent()

        val circuit = json.decodeFromString<CircuitGraph>(brokenEdgeJson)
        val exception = assertThrows<Exception> {
            validator.validate(circuit)
        }
        assertNotNull(exception.message)
    }
}