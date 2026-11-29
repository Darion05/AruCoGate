// File: IrReader.kt
package com.example.p8b_vhdl_backend

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * The graph file reader (SDD section 6.3): turns Circuit Graph IR v1 JSON into a [CircuitGraph], or rejects it.
 *
 * Everything found here is a Validation Rejection ([CircuitValidationException]), never a processing failure:
 *  - SRS PR-03: input larger than 1,000,000 bytes (exactly 1,000,000 is accepted);
 *  - SRS P8J-IF-01 and P8J-STD-03: the format version. `irVersion` is a mandatory top-level field and must be the JSON
 *    integer 1. It is checked first, before any other field, because without a valid version there is no format to check
 *    the rest against. A file without it is NOT read as version 1. A missing, null or wrongly typed value is a
 *    P8B-FR-01 diagnostic (the field is named); an integer that is not 1 is a P8J-IF-01 "unsupported version" diagnostic;
 *  - SRS P8B-FR-01: text that is not UTF-8 or not valid JSON (the diagnostic gives the line and column), and a missing
 *    or wrongly typed required field (the diagnostic gives the field). Empty fields and port widths other than 1 are
 *    P8B-FR-01 checks made by [CircuitValidator], so that they are reported together with the VR rules;
 *  - SRS VR-06: a gate type other than AND, OR, NOT, NAND, NOR or XOR (the diagnostic names the gate).
 * Unknown extra fields are ignored. Signal names are checked by the validator (VR-11), not here.
 */
object IrReader {

    /** SRS PR-03: the largest accepted IR, in bytes. */
    const val MAX_IR_BYTES = 1_000_000

    const val INPUT_RULE = "P8B-FR-01"
    const val SIZE_RULE = "PR-03"
    /** Rule reported for an IR version P8B does not read (SRS P8J-IF-01). */
    const val VERSION_RULE = "P8J-IF-01"
    /** The only IR format version this P8B reads. */
    const val SUPPORTED_IR_VERSION = 1

    private val JSON_INTEGER = Regex("^-?[0-9]+$")

    private val json = Json

    /** Reads IR from the raw bytes of a file: checks the size and the UTF-8 encoding first. */
    fun read(bytes: ByteArray): CircuitGraph {
        checkSize(bytes.size)
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            reject(diag(INPUT_RULE, null, "The file is not valid UTF-8 text."))
        }
        return parse(text)
    }

    /** Reads IR text (as handed over inside the app); its size is measured in UTF-8 bytes. */
    fun read(text: String): CircuitGraph {
        checkSize(text.toByteArray(Charsets.UTF_8).size)
        return parse(text)
    }

    /** SRS P8J-IF-01: the version must be present, a JSON integer, and supported. Anything else is rejected, and nothing else is read. */
    private fun checkVersion(obj: JsonObject) {
        val v = obj["irVersion"]
        val expected = "the JSON integer $SUPPORTED_IR_VERSION"
        when {
            v == null -> reject(diag(INPUT_RULE, "irVersion",
                "Required field 'irVersion' is missing. Every circuit file must say which IR format version it uses: add \"irVersion\": $SUPPORTED_IR_VERSION. A file without a version is not read as version $SUPPORTED_IR_VERSION."))
            v is JsonNull -> reject(diag(INPUT_RULE, "irVersion", "Field 'irVersion' is null; it must be $expected."))
            v !is JsonPrimitive || v.isString || !JSON_INTEGER.matches(v.content) -> reject(diag(INPUT_RULE, "irVersion",
                "Field 'irVersion' must be a JSON integer (for example $SUPPORTED_IR_VERSION), not ${describe(v)}."))
            v.content.toBigInteger() != SUPPORTED_IR_VERSION.toBigInteger() -> reject(diag(VERSION_RULE, "irVersion",
                "Unsupported IR version ${v.content}. This program reads only IR version $SUPPORTED_IR_VERSION. Write the circuit file with \"irVersion\": $SUPPORTED_IR_VERSION, or use a program that reads version ${v.content}."))
        }
    }

    private fun describe(v: JsonElement): String = when {
        v is JsonPrimitive && v.isString -> "the text \"${v.content.take(30)}\""
        v is JsonPrimitive -> "the value ${v.content.take(30)}"
        v is JsonArray -> "an array"
        else -> "an object"
    }

    private fun checkSize(size: Int) {
        if (size > MAX_IR_BYTES) reject(
            diag(SIZE_RULE, null, "The IR file is $size bytes; the limit is $MAX_IR_BYTES bytes. Use a smaller circuit file.")
        )
    }

    private fun parse(text: String): CircuitGraph {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            reject(diag(INPUT_RULE, null, "The file is not valid JSON${where(text, e.message)}: ${firstLine(e.message)}"))
        }
        val problems = mutableListOf<Diagnostic>()
        val obj = root as? JsonObject ?: reject(diag(INPUT_RULE, null, "The file must contain one JSON object (the circuit)."))
        checkVersion(obj)

        val entityName = string(obj, "entityName", "entityName", problems)

        val ports = array(obj, "ports", "ports", problems)?.mapIndexedNotNull { i, el ->
            val path = "ports[$i]"
            val p = el as? JsonObject ?: run { problems += diag(INPUT_RULE, path, "Field '$path' must be an object."); return@mapIndexedNotNull null }
            val name = string(p, "name", "$path.name", problems)
            val dir = string(p, "direction", "$path.direction", problems)
            val direction = when (dir) {
                null -> null
                "IN" -> PortDirection.IN
                "OUT" -> PortDirection.OUT
                else -> { problems += diag(INPUT_RULE, "$path.direction", "Field '$path.direction' must be \"IN\" or \"OUT\", not \"$dir\"."); null }
            }
            val widthEl = p["width"]
            val width = (widthEl as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            when {
                widthEl == null || widthEl is JsonNull ->
                    problems += diag(INPUT_RULE, "$path.width", "Required field '$path.width' is missing.")
                width == null ->
                    problems += diag(INPUT_RULE, "$path.width", "Field '$path.width' must be an integer.")
            }
            if (name != null && direction != null) Port(name, direction, width ?: 1) else null
        }

        val nodes = array(obj, "nodes", "nodes", problems)?.mapIndexedNotNull { i, el ->
            val path = "nodes[$i]"
            val n = el as? JsonObject ?: run { problems += diag(INPUT_RULE, path, "Field '$path' must be an object."); return@mapIndexedNotNull null }
            val id = string(n, "id", "$path.id", problems)
            val typeText = string(n, "type", "$path.type", problems)
            val type = typeText?.let { t -> NodeType.values().firstOrNull { it.name == t } }
            if (typeText != null && type == null) problems += diag(
                "VR-06", id ?: path,
                "Gate '${id ?: path}' has type \"$typeText\", which is not supported. Only AND, OR, NOT, NAND, NOR and XOR gates are supported."
            )
            val label = (n["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (id != null && type != null) Node(id, type, label) else null
        }

        val edges = array(obj, "edges", "edges", problems)?.mapIndexedNotNull { i, el ->
            val path = "edges[$i]"
            val e = el as? JsonObject ?: run { problems += diag(INPUT_RULE, path, "Field '$path' must be an object."); return@mapIndexedNotNull null }
            val id = string(e, "id", "$path.id", problems)
            val src = string(e, "sourceNodeId", "$path.sourceNodeId", problems)
            val srcPort = string(e, "sourcePort", "$path.sourcePort", problems)
            val dst = string(e, "targetNodeId", "$path.targetNodeId", problems)
            val dstPort = string(e, "targetPort", "$path.targetPort", problems)
            val signalEl = e["signalName"]
            val signal = when {
                signalEl == null || signalEl is JsonNull -> null           // reported by VR-11
                signalEl is JsonPrimitive && signalEl.isString -> signalEl.content
                else -> { problems += diag(INPUT_RULE, "$path.signalName", "Field '$path.signalName' must be a string."); null }
            }
            if (id != null && src != null && srcPort != null && dst != null && dstPort != null)
                Edge(id, src, srcPort, dst, dstPort, signal) else null
        }

        if (problems.isNotEmpty()) throw CircuitValidationException(problems)
        return CircuitGraph(entityName!!, ports!!, nodes!!, edges!!)
    }

    private fun string(obj: JsonObject, key: String, path: String, problems: MutableList<Diagnostic>): String? {
        val el = obj[key]
        return when {
            el == null || el is JsonNull -> { problems += diag(INPUT_RULE, path, "Required field '$path' is missing."); null }
            el is JsonPrimitive && el.isString -> el.content
            else -> { problems += diag(INPUT_RULE, path, "Field '$path' must be a string."); null }
        }
    }

    private fun array(obj: JsonObject, key: String, path: String, problems: MutableList<Diagnostic>): List<JsonElement>? {
        val el = obj[key]
        return when (el) {
            null, is JsonNull -> { problems += diag(INPUT_RULE, path, "Required field '$path' is missing."); null }
            is JsonArray -> el
            else -> { problems += diag(INPUT_RULE, path, "Field '$path' must be a list."); null }
        }
    }

    /** " at line L, column C" from the parser's character offset, or "" if the message has none. */
    internal fun where(text: String, message: String?): String {
        val offset = Regex("offset (\\d+)").find(message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: return ""
        val upTo = text.substring(0, offset.coerceIn(0, text.length))
        val line = upTo.count { it == '\n' } + 1
        val column = offset - (upTo.lastIndexOf('\n') + 1) + 1
        return " at line $line, column $column"
    }

    private fun firstLine(message: String?): String =
        message.orEmpty().lineSequence().first().replace(Regex("^Unexpected JSON token at offset \\d+: "), "")
            .replace(Regex(" at path: .*$"), "").trim().ifEmpty { "syntax error" }

    private fun diag(rule: String, element: String?, message: String) =
        Diagnostic(DiagnosticSeverity.ERROR, rule, element, message)

    private fun reject(d: Diagnostic): Nothing = throw CircuitValidationException(listOf(d))
}
