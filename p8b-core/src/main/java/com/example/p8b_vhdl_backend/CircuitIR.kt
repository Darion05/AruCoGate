// File: CircuitIR.kt
package com.example.p8b_vhdl_backend

import kotlin.OptIn
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@OptIn(InternalSerializationApi::class)
@Serializable
data class Signal(
    val name: String,
    val width: Int = 1
)

@OptIn(InternalSerializationApi::class)
@Serializable
data class CircuitGraph(
    val entityName: String,
    val ports: List<Port>,
    val nodes: List<Node>,
    val edges: List<Edge>
)

@OptIn(InternalSerializationApi::class)
@Serializable
data class Port(
    val name: String,
    val direction: PortDirection, // IN or OUT
    val width: Int = 1
)

@Suppress("unused")
@OptIn(InternalSerializationApi::class)
@Serializable
enum class PortDirection {
    @SerialName("IN") IN,
    @SerialName("OUT") OUT
}

@OptIn(InternalSerializationApi::class)
@Serializable
data class Node(
    val id: String,
    val type: NodeType, // AND, OR, NOT, NAND, NOR, XOR
    val label: String? = null
)

@OptIn(InternalSerializationApi::class)
@Serializable
enum class NodeType {
    AND, OR, NOT, NAND, NOR, XOR
}

@OptIn(InternalSerializationApi::class)
@Serializable
data class Edge(
    val id: String,
    val sourceNodeId: String,
    val sourcePort: String, // e.g., "out" or "Z"
    val targetNodeId: String,
    val targetPort: String, // e.g., "A", "B"
    val signalName: String? = null,
    val width: Int = 1
)