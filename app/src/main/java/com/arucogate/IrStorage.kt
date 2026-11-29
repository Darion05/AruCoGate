package com.arucogate

import android.content.Context
import android.net.Uri
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The approved circuit's IR file, written on Confirm (SRS P8A-FR-09): internal app-private storage,
 * filesDir/ir/logic_gates_yyyyMMdd_HHmmss.json, which other apps cannot read (P8J-SEC-01) and which is excluded from
 * backup (AndroidManifest). A name already in use gets a numbered suffix, so a saved IR is never overwritten
 * (P8J-SEC-03). This file is what the app hands to P8B.
 */
fun saveGateJson(context: Context, json: String): File {
    val dir = File(context.filesDir, "ir")
    if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException("Could not create the folder ${dir.path}")
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    var n = 1
    while (true) {
        val file = File(dir, if (n == 1) "logic_gates_$stamp.json" else "logic_gates_${stamp}_$n.json")
        if (file.createNewFile()) {
            file.writeText(json, Charsets.UTF_8)
            return file
        }
        n++
    }
}

/** Internal app-private folder where P8B saves generated VHDL (P8J-SEC-01). */
fun vhdlFolder(context: Context): File = File(context.filesDir, "vhdl")

/**
 * Optional user copy (SRS P8A-FR-09 JSON copy, P8J-FR-04 .vhd copy): copies a saved file, byte for byte, to a
 * document the user chose with the system "Save to…" picker (Storage Access Framework, ACTION_CREATE_DOCUMENT).
 * No storage permission, no network; works on API 19+.
 */
fun copyIrToDocument(context: Context, sourcePath: String, target: Uri) {
    val bytes = File(sourcePath).readBytes()
    val out = context.contentResolver.openOutputStream(target, "wt")
        ?: throw IllegalStateException("Could not open the chosen file for writing")
    out.use { it.write(bytes) }
}
