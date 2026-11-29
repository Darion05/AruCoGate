@file:Suppress("unused")

package com.example.p8b_vhdl_backend

import java.io.File

class VhdlExportException(message: String, cause: Throwable? = null) : Exception(message, cause)

class VhdlExporter(
    private val outputDirectoryPath: String = "build/generated_vhdl"
) {

    /**
     * Exports the generated VHDL source string to a .vhd file on the local file system.
     *
     * @param entityName The name of the top-level VHDL entity (used for the filename).
     * @param vhdlContent The generated VHDL source code string.
     * @return The absolute File object pointing to the written .vhd file.
     */
    fun export(entityName: String, vhdlContent: String): File {
        return try {
            val directory = File(outputDirectoryPath)
            if (!directory.exists()) {
                directory.mkdirs()
            }
            val file = File(directory, "$entityName.vhd")
            file.writeText(vhdlContent)
            file
        } catch (e: Exception) {
            throw VhdlExportException("Failed to write VHDL output file for entity: $entityName", e)
        }
    }
}