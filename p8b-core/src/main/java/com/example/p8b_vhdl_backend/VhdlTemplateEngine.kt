@file:Suppress("SpellCheckingInspection", "unused")

package com.example.p8b_vhdl_backend


import java.time.LocalDate

object VhdlTemplateEngine {


    fun generateHeader(entityName: String, description: String = "Auto-generated structural VHDL from Circuit IR v1"): String {
        val date = LocalDate.now().toString()
        return """
        ----------------------------------------------------------------------------------
        -- Course HDL Artefact Convention v1 (ECO-StR5.1)
        -- File Name:    ${entityName}.vhd
        -- Module:       $entityName
        -- Description:  $description
        -- Generated:    $date
        ----------------------------------------------------------------------------------
        
        """.trimIndent()
    }

    fun generateLibraries(): String {
        return """
        library IEEE;
        use IEEE.STD_LOGIC_1164.ALL;
        use IEEE.NUMERIC_STD.ALL;
        
        """.trimIndent()
    }

    fun generateEntity(entityName: String, ports: List<Port>): String {
        val sb = StringBuilder()
        sb.appendLine("entity $entityName is")
        sb.appendLine("    Port (")

        val formattedPorts = ports.mapIndexed { index, port ->
            val dir = if (port.direction == PortDirection.IN) "in " else "out"
            val type = if (port.width == 1) {
                "STD_LOGIC"
            } else {
                "STD_LOGIC_VECTOR(${port.width - 1} downto 0)"
            }
            val semicolon = if (index < ports.size - 1) ";" else ""
            "        ${port.name.padEnd(16)} : $dir $type$semicolon"
        }

        formattedPorts.forEach { sb.appendLine(it) }
        sb.appendLine("    );")
        sb.append("end entity $entityName;")

        return sb.toString()
    }

    fun generateArchitecture(
        entityName: String,
        signals: List<Signal>,
        statements: List<String>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("architecture Behavioral of $entityName is")
        sb.appendLine()

        if (signals.isNotEmpty()) {
            sb.appendLine("    -- Internal Signal Declarations")
            for (sig in signals) {
                val type = if (sig.width == 1) "STD_LOGIC" else "STD_LOGIC_VECTOR(${sig.width - 1} downto 0)"
                sb.appendLine("    signal ${sig.name.padEnd(20)} : $type;")
            }
            sb.appendLine()
        }

        sb.appendLine("begin")
        sb.appendLine()

        sb.appendLine("    -- Concurrent Functional Logic Assignments")
        for (stmt in statements) {
            sb.appendLine("    $stmt")
        }

        sb.appendLine()
        sb.append("end architecture Behavioral;")

        return sb.toString()
    }
}