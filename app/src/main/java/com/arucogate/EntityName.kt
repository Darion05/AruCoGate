package com.arucogate

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Rules for the IR entityName, which P8B turns into the VHDL entity name. Lower case only (D-08, CR-01.50; provisional). */
object EntityName {

    private val PATTERN = Regex("^[a-z](_?[a-z0-9])*$")

    /** IEEE 1076-2008 reserved words (VHDL identifiers are case-insensitive). */
    val RESERVED: Set<String> = setOf(
        "abs", "access", "after", "alias", "all", "and", "architecture", "array", "assert",
        "assume", "assume_guarantee", "attribute", "begin", "block", "body", "buffer", "bus",
        "case", "component", "configuration", "constant", "context", "cover", "default",
        "disconnect", "downto", "else", "elsif", "end", "entity", "exit", "fairness", "file",
        "for", "force", "function", "generate", "generic", "group", "guarded", "if", "impure",
        "in", "inertial", "inout", "is", "label", "library", "linkage", "literal", "loop", "map",
        "mod", "nand", "new", "next", "nor", "not", "null", "of", "on", "open", "or", "others",
        "out", "package", "parameter", "port", "postponed", "procedure", "process", "property",
        "protected", "pure", "range", "record", "register", "reject", "release", "rem", "report",
        "restrict", "restrict_guarantee", "return", "rol", "ror", "select", "sequence",
        "severity", "shared", "signal", "sla", "sll", "sra", "srl", "strong", "subtype", "then",
        "to", "transport", "type", "unaffected", "units", "until", "use", "variable", "vmode",
        "vprop", "vunit", "wait", "when", "while", "with", "xnor", "xor"
    )

    /** Returns null if [name] is valid, otherwise a message for the user. */
    fun validate(name: String): String? = when {
        name.isEmpty() -> "Enter a name."
        !PATTERN.matches(name) ->
            "Start with a lower-case letter; use only lower-case letters, digits and single underscores; don't end with _."
        name.lowercase(Locale.ROOT) in RESERVED ->
            "\"$name\" is a VHDL reserved word. Choose another name."
        else -> null
    }

    fun default(now: Date): String =
        "circuit_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(now)
}
