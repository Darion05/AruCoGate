// File: HdlExporter.kt
package com.example.p8b_vhdl_backend

import java.io.File
import java.io.IOException

/**
 * Saves the generated design as one UTF-8 file in the output directory (SRS P8B-FR-04, HDL convention rules 2 and 3).
 *
 * The file is `<entityName>.vhd`; if that name is taken, the smallest free numbered name from `<entityName>_2.vhd`
 * upwards is used. An existing file is never overwritten (SRS P8J-SEC-03): the name is claimed with
 * [File.createNewFile], which is atomic, so even a file that appears between the check and the write is kept. The
 * top-level entity inside the file keeps its name; only the file name carries the number. The saved file is returned.
 *
 * A failure (the folder cannot be created, the path is not a folder, the write fails) throws [IOException] whose
 * message names the affected path (SRS P8B-FR-06). java.io only, so it also runs on Android before API 26.
 */
class HdlExporter(
    private val outputDirectoryPath: String = "build/generated_vhdl"
) {

    fun exportVhdl(entityName: String, vhdlCode: String): File {
        val directory = File(outputDirectoryPath)
        if (!directory.isDirectory) {
            if (directory.exists()) throw IOException("Cannot save VHDL: output path ${directory.path} is not a folder.")
            if (!directory.mkdirs() && !directory.isDirectory)
                throw IOException("Cannot save VHDL: could not create the output folder ${directory.path}.")
        }
        var n = 1
        while (true) {
            val target = File(directory, if (n == 1) "$entityName.vhd" else "${entityName}_$n.vhd")
            val claimed = try {
                target.createNewFile()
            } catch (e: IOException) {
                throw IOException("Cannot save VHDL to ${target.path}: ${e.message ?: e.javaClass.simpleName}", e)
            }
            if (claimed) {
                try {
                    target.writeText(vhdlCode, Charsets.UTF_8)
                } catch (e: IOException) {
                    throw IOException("Cannot save VHDL to ${target.path}: ${e.message ?: e.javaClass.simpleName}", e)
                }
                return target
            }
            n = if (n == 1) 2 else n + 1
        }
    }
}
