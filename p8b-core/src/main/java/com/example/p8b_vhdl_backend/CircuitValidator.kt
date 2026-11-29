// File: CircuitValidator.kt
package com.example.p8b_vhdl_backend

/**
 * Applies the graph validation rules of SRS Table 1 (VR-01 to VR-11) to a circuit read by [IrReader].
 *
 * Every rule is checked and all violations are collected. If any is found, [validate] throws
 * [CircuitValidationException] and no VHDL may be generated (SRS P8B-FR-02). Otherwise it returns the non-blocking
 * warnings of the note under SRS Table 1: an unused circuit input and an undriven circuit output.
 *
 * Terminals (SDD section 8.1): a gate end names a gate ID and one of its pins (inputs A and B, or A only for NOT; output
 * Z); a circuit-port end is `PORT:<name>`. The terminal strings of a port end, `out` for a circuit input and `in` for a
 * circuit output, are shown in SDD Appendix A, written by P8A, and defined in the archived, not approved IR specification
 * proposal (section 3); the SDD text does not state them. They are enforced as VR-03's "valid terminals" until the agreed
 * IR specification (SRS action G9) says otherwise; if G9 settles on other strings, change the two constants below.
 */
class CircuitValidator {

    fun validate(circuit: CircuitGraph): List<Diagnostic> {
        val diagnostics = mutableListOf<Diagnostic>()
        fun error(rule: String, element: String?, message: String) {
            diagnostics += Diagnostic(DiagnosticSeverity.ERROR, rule, element, message)
        }

        // SRS P8B-FR-01: the entity name, ports and nodes are not empty; every port has width 1.
        if (circuit.entityName.isEmpty()) error(IrReader.INPUT_RULE, "entityName", "Field 'entityName' must not be empty.")
        if (circuit.ports.isEmpty()) error(IrReader.INPUT_RULE, "ports", "Field 'ports' must not be empty.")
        if (circuit.nodes.isEmpty()) error(IrReader.INPUT_RULE, "nodes", "Field 'nodes' must not be empty.")
        circuit.ports.filter { it.width != 1 }.forEach {
            error(IrReader.INPUT_RULE, it.name,
                "Unsupported width ${it.width} on port '${it.name}': only single-bit ports (width 1) are supported.")
        }

        val portsByName = circuit.ports.associateBy { it.name }
        val nodesById = circuit.nodes.associateBy { it.id }

        // VR-01: a valid lowercase VHDL-2008 basic identifier, no consecutive or trailing underscores, not reserved.
        val entity = circuit.entityName
        if (!LOWERCASE_IDENTIFIER.matches(entity) || VhdlNames.isReserved(entity)) {
            error(
                "VR-01", entity.ifBlank { null },
                "Entity name '$entity' is invalid. It must start with a lowercase letter and contain only lowercase " +
                    "letters, digits and single underscores (not at the end), and must not be a VHDL reserved word."
            )
        }

        // VR-02: port names are legal and not reserved; ports unique within the port list and node IDs unique within
        // the node list, ignoring letter case.
        for (p in circuit.ports) {
            if (!VhdlNames.isBasicIdentifier(p.name) || VhdlNames.isReserved(p.name)) error(
                "VR-02", p.name,
                "Port name '${p.name}' is not a valid VHDL-2008 identifier or is a reserved word."
            )
        }
        circuit.ports.groupBy { it.name.lowercase() }.values.filter { it.size > 1 }.forEach { same ->
            error("VR-02", same.first().name,
                "Port name '${same.first().name}' is used ${same.size} times (names that differ only in letter case count as the same).")
        }
        circuit.nodes.groupBy { it.id.lowercase() }.values.filter { it.size > 1 }.forEach { same ->
            error("VR-02", same.first().id,
                "Gate ID '${same.first().id}' is used ${same.size} times (IDs that differ only in letter case count as the same).")
        }

        // The entity name decides the names of the file's design units: the entity itself and one gate definition per
        // gate type used, `<entity>_<type>_gate`. A circuit port must not share a name with either (VHDL ignores letter
        // case), or the generator cannot write the file. The entity name is the one the user can change, so this is
        // reported against the entity name (VR-01) with the clash spelled out.
        if (entity.isNotBlank()) {
            circuit.ports.filter { it.name.equals(entity, ignoreCase = true) }.forEach { p ->
                error("VR-01", entity, "Entity name '$entity' is also the name of the circuit port '${p.name}' (VHDL ignores letter case). Choose a different entity name.")
            }
            circuit.nodes.map { it.type }.distinct().forEach { type ->
                val gateDefinition = "${entity}_${type.name.lowercase()}_gate"
                circuit.ports.filter { it.name.equals(gateDefinition, ignoreCase = true) }.forEach { p ->
                    error("VR-01", entity, "Entity name '$entity' would name the ${type.name} gate definition '$gateDefinition', which is also the name of the circuit port '${p.name}'. Choose a different entity name.")
                }
            }
        }

        // VR-03: each connection references existing gates/ports and valid terminals, runs from a circuit input or a
        // gate output to a gate input or a circuit output, and is not repeated.
        val validEdges = mutableListOf<Edge>()
        for (e in circuit.edges) {
            val sourceProblem = when {
                e.sourceNodeId.startsWith(PORT_PREFIX) -> {
                    val port = portsByName[e.sourceNodeId.removePrefix(PORT_PREFIX)]
                    when {
                        port == null -> "it starts at '${e.sourceNodeId}', which is not a circuit port"
                        port.direction != PortDirection.IN -> "it starts at circuit output '${port.name}'; a connection must start at a circuit input or a gate output"
                        e.sourcePort != PORT_SOURCE_TERMINAL -> "it starts at circuit input '${port.name}' with terminal '${e.sourcePort}'; the terminal of a circuit input is '$PORT_SOURCE_TERMINAL'"
                        else -> null
                    }
                }
                nodesById[e.sourceNodeId] == null -> "it starts at '${e.sourceNodeId}', which is neither a gate nor a circuit port (PORT:<name>)"
                e.sourcePort != OUTPUT_PIN -> "it starts at pin '${e.sourcePort}' of gate '${e.sourceNodeId}'; a connection must start at the gate's output pin Z"
                else -> null
            }
            val targetProblem = when {
                e.targetNodeId.startsWith(PORT_PREFIX) -> {
                    val port = portsByName[e.targetNodeId.removePrefix(PORT_PREFIX)]
                    when {
                        port == null -> "it ends at '${e.targetNodeId}', which is not a circuit port"
                        port.direction != PortDirection.OUT -> "it ends at circuit input '${port.name}'; a connection must end at a gate input or a circuit output"
                        e.targetPort != PORT_TARGET_TERMINAL -> "it ends at circuit output '${port.name}' with terminal '${e.targetPort}'; the terminal of a circuit output is '$PORT_TARGET_TERMINAL'"
                        else -> null
                    }
                }
                nodesById[e.targetNodeId] == null -> "it ends at '${e.targetNodeId}', which is neither a gate nor a circuit port (PORT:<name>)"
                e.targetPort !in inputPins(nodesById.getValue(e.targetNodeId).type) ->
                    "it ends at pin '${e.targetPort}' of gate '${e.targetNodeId}' (${nodesById.getValue(e.targetNodeId).type}), " +
                        "whose input pins are ${inputPins(nodesById.getValue(e.targetNodeId).type).joinToString(" and ")}"
                else -> null
            }
            listOfNotNull(sourceProblem, targetProblem).forEach { error("VR-03", e.id, "Connection '${e.id}' is invalid: $it.") }
            if (sourceProblem == null && targetProblem == null) validEdges += e
        }
        validEdges.groupBy { source(it) to target(it) }.values.filter { it.size > 1 }.forEach { repeated ->
            error("VR-03", repeated.first().id,
                "Connections ${repeated.joinToString(", ") { "'${it.id}'" }} repeat the same connection from " +
                    "${source(repeated.first())} to ${target(repeated.first())}.")
        }

        // VR-04: every required gate input pin has a valid incoming connection.
        for (node in circuit.nodes) {
            val missing = inputPins(node.type).filter { pin ->
                validEdges.none { it.targetNodeId == node.id && it.targetPort == pin }
            }
            if (missing.isNotEmpty()) error(
                "VR-04", node.id,
                "Input pin${if (missing.size > 1) "s" else ""} ${missing.joinToString(" and ")} of gate '${node.id}' " +
                    "(${node.type}) ${if (missing.size > 1) "have" else "has"} no connection."
            )
        }

        // VR-05: no destination pin and no signal net is driven by more than one distinct source.
        validEdges.groupBy { target(it) }.forEach { (dest, edges) ->
            val sources = edges.map { source(it) }.distinct()
            if (sources.size > 1) error("VR-05", dest,
                "$dest is driven by ${sources.size} different sources (${sources.joinToString(", ")}); only one source may drive it.")
        }
        validEdges.filter { !it.signalName.isNullOrBlank() }.groupBy { it.signalName!!.trim().lowercase() }.forEach { (_, edges) ->
            val sources = edges.map { source(it) }.distinct()
            if (sources.size > 1) error("VR-05", edges.first().signalName,
                "Signal '${edges.first().signalName}' is driven by ${sources.size} different sources (${sources.joinToString(", ")}); only one source may drive a net.")
        }

        // VR-06 (unsupported gate types) is applied by IrReader: a CircuitGraph can only hold the six supported types.

        // VR-07: no feedback, directly or through other gates.
        val graphAdjacency = mutableMapOf<String, MutableList<String>>()
        circuit.nodes.forEach { graphAdjacency[it.id] = mutableListOf() }
        circuit.edges.forEach { edge ->
            if (edge.sourceNodeId in nodesById && edge.targetNodeId in nodesById) {
                graphAdjacency[edge.sourceNodeId]?.add(edge.targetNodeId)
            }
        }
        val visited = mutableSetOf<String>()
        val recursionStack = mutableSetOf<String>()
        fun hasCycle(nodeId: String): Boolean {
            visited.add(nodeId)
            recursionStack.add(nodeId)
            for (neighbor in graphAdjacency[nodeId] ?: emptyList()) {
                if (neighbor !in visited && hasCycle(neighbor)) return true
                else if (neighbor in recursionStack) return true
            }
            recursionStack.remove(nodeId)
            return false
        }
        for (node in circuit.nodes) {
            if (node.id !in visited && hasCycle(node.id)) {
                error("VR-07", node.id, "Combinational feedback loop detected involving node '${node.id}'.")
                break
            }
        }

        // VR-08: at most eight gates.
        if (circuit.nodes.size > MAX_GATES) error(
            "VR-08", null,
            "Circuit contains ${circuit.nodes.size} gates, exceeding the maximum allowed limit of $MAX_GATES gates."
        )

        // VR-09: every gate output connects to at least one gate input or circuit output.
        for (node in circuit.nodes) {
            if (validEdges.none { it.sourceNodeId == node.id }) error(
                "VR-09", node.id,
                "The output of gate '${node.id}' (${node.type}) is not connected to any gate input or circuit output."
            )
        }

        // VR-10: at least one gate, one circuit input and one circuit output.
        val missingContents = listOfNotNull(
            "a gate".takeIf { circuit.nodes.isEmpty() },
            "a circuit input".takeIf { circuit.ports.none { it.direction == PortDirection.IN } },
            "a circuit output".takeIf { circuit.ports.none { it.direction == PortDirection.OUT } }
        )
        if (missingContents.isNotEmpty()) error(
            "VR-10", entity.ifBlank { null },
            "The circuit has no ${missingContents.joinToString(", no ")}. It needs at least one gate, one circuit input and one circuit output."
        )

        // VR-11: every connection has a legal signal name; all connections of one net share it (a branch to a circuit output
        // included); it does not clash with another name in the design.
        for (e in circuit.edges) {
            val name = e.signalName?.trim().orEmpty()
            when {
                name.isEmpty() -> error("VR-11", e.id, "Connection '${e.id}' has no signal name.")
                !VhdlNames.isBasicIdentifier(name) || VhdlNames.isReserved(name) -> error(
                    "VR-11", e.id,
                    "Connection '${e.id}' has signal name '$name', which is not a valid VHDL-2008 identifier or is a reserved word."
                )
            }
        }
        // One name per electrical net. A net is every edge from one source terminal: a circuit input, or a gate's output Z.
        // All of its edges carry the same name, whether they end at a gate input or at a circuit output (a branch that feeds
        // a circuit output is part of the net, SRS P8A-FR-05). Two different sources that share a name are a different
        // fault, two drivers (VR-05, above).
        val namedEdges = validEdges.filter { !it.signalName.isNullOrBlank() }
        namedEdges.groupBy { source(it) }.forEach { (src, edges) ->
            val netNames = edges.map { it.signalName!!.trim() }.distinctBy { it.lowercase() }
            if (netNames.size > 1) error(
                "VR-11", src,
                "The connections from $src use different signal names (${netNames.joinToString(", ")}); all connections of one net " +
                    "must share one name, including a connection to a circuit output."
            )
            val netName = netNames.first()
            // A net driven by a gate and loaded by gate inputs becomes a VHDL signal: its name must not clash. (A net that
            // only feeds circuit outputs is written with the output ports' own names; no signal is declared for it.)
            if (!src.startsWith(PORT_PREFIX) && edges.any { !it.targetNodeId.startsWith(PORT_PREFIX) }) {
                val drivenOutputs = edges.filter { it.targetNodeId.startsWith(PORT_PREFIX) }.map { it.targetNodeId.removePrefix(PORT_PREFIX).lowercase() }
                val clash = when {
                    netName.equals(entity, ignoreCase = true) -> "the entity name"
                    circuit.ports.any { it.name.equals(netName, ignoreCase = true) && it.name.lowercase() !in drivenOutputs } -> "a circuit port"
                    NodeType.values().any { "${entity}_${it.name.lowercase()}_gate".equals(netName, ignoreCase = true) } -> "a gate definition"
                    else -> null
                }
                if (clash != null) error("VR-11", netName, "Signal name '$netName' is also the name of $clash; choose a different signal name.")
            }
        }

        if (diagnostics.isNotEmpty()) throw CircuitValidationException(diagnostics)

        // Non-blocking warnings (note under SRS Table 1).
        val warnings = mutableListOf<Diagnostic>()
        for (p in circuit.ports) {
            if (p.direction == PortDirection.IN && validEdges.none { it.sourceNodeId == PORT_PREFIX + p.name }) warnings += Diagnostic(
                DiagnosticSeverity.WARNING, WARNING_UNUSED_INPUT, p.name,
                "Circuit input '${p.name}' is not connected to anything. VHDL is still generated."
            )
            if (p.direction == PortDirection.OUT && validEdges.none { it.targetNodeId == PORT_PREFIX + p.name }) warnings += Diagnostic(
                DiagnosticSeverity.WARNING, WARNING_UNDRIVEN_OUTPUT, p.name,
                "Circuit output '${p.name}' is not driven by anything. VHDL is still generated."
            )
        }
        return warnings
    }

    private fun source(e: Edge) = if (e.sourceNodeId.startsWith(PORT_PREFIX)) e.sourceNodeId else "${e.sourceNodeId}.${e.sourcePort}"
    private fun target(e: Edge) = if (e.targetNodeId.startsWith(PORT_PREFIX)) e.targetNodeId else "${e.targetNodeId}.${e.targetPort}"

    companion object {
        const val PORT_PREFIX = "PORT:"
        const val OUTPUT_PIN = "Z"
        /** A circuit input used as the source of an edge has terminal `out`; a circuit output used as a target has `in` (SDD Appendix A, P8A output, archived IR spec proposal section 3; to be confirmed under SRS action G9). */
        const val PORT_SOURCE_TERMINAL = "out"
        const val PORT_TARGET_TERMINAL = "in"
        const val MAX_GATES = 8
        const val WARNING_UNUSED_INPUT = "WARN-UNUSED-INPUT"
        const val WARNING_UNDRIVEN_OUTPUT = "WARN-UNDRIVEN-OUTPUT"

        private val LOWERCASE_IDENTIFIER = Regex("^[a-z]([a-z0-9]|_(?=[a-z0-9]))*$")

        fun inputPins(type: NodeType): List<String> = if (type == NodeType.NOT) listOf("A") else listOf("A", "B")
    }
}

/** VHDL-2008 basic identifiers and reserved words (IEEE Std 1076-2008, sections 15.4.2 and 15.10). */
object VhdlNames {
    private val BASIC_IDENTIFIER = Regex("^[A-Za-z]([A-Za-z0-9]|_(?=[A-Za-z0-9]))*$")

    private val RESERVED = setOf(
        "abs", "access", "after", "alias", "all", "and", "architecture", "array", "assert", "assume", "assume_guarantee",
        "attribute", "begin", "block", "body", "buffer", "bus", "case", "component", "configuration", "constant", "context",
        "cover", "default", "disconnect", "downto", "else", "elsif", "end", "entity", "exit", "fairness", "file", "for",
        "force", "function", "generate", "generic", "group", "guarded", "if", "impure", "in", "inertial", "inout", "is",
        "label", "library", "linkage", "literal", "loop", "map", "mod", "nand", "new", "next", "nor", "not", "null", "of",
        "on", "open", "or", "others", "out", "package", "parameter", "port", "postponed", "procedure", "process", "property",
        "protected", "pure", "range", "record", "register", "reject", "release", "rem", "report", "restrict",
        "restrict_guarantee", "return", "rol", "ror", "select", "sequence", "severity", "shared", "signal", "sla", "sll",
        "sra", "srl", "strong", "subtype", "then", "to", "transport", "type", "unaffected", "units", "until", "use",
        "variable", "vmode", "vprop", "vunit", "wait", "when", "while", "with", "xnor", "xor"
    )

    fun isBasicIdentifier(name: String) = BASIC_IDENTIFIER.matches(name)
    fun isReserved(name: String) = name.lowercase() in RESERVED
}
