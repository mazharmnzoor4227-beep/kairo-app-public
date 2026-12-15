package com.mazharansari.lumi

import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

var failures = 0
fun check(name: String, ok: Boolean, detail: String = "") {
    println((if (ok) "PASS " else "FAIL ") + name + if (detail.isNotEmpty()) " — $detail" else "")
    if (!ok) failures++
}

fun main() {
    // The exact Mazhar case: file-only message, trimmed, no leading newline.
    val only = AttachText.parseSuffix("[Master prompt (2).txt]")
    check("file-only suffix parses", only != null && only.names == listOf("Master prompt (2).txt") && only.body.isEmpty(), "$only")
    val withText = AttachText.parseSuffix("ye banao\n[notes.md, data.json]")
    check("text+files suffix", withText != null && withText.body == "ye banao" && withText.names.size == 2)
    check("ordinary brackets not eaten", AttachText.parseSuffix("array [1, 2] dekho") == null)
    check("bracket word not eaten", AttachText.parseSuffix("[hello]") == null)
    check("camera photo", AttachText.parseSuffix("[Camera photo]")?.names == listOf("Camera photo"))

    check("txt is text", AttachText.isTextFile("a.txt", ""))
    check("code is text", AttachText.isTextFile("Main.kt", "application/octet-stream"))
    check("csv mime", AttachText.isTextFile("x", "text/csv"))
    check("png not text", !AttachText.isTextFile("a.png", "image/png"))

    val long = "x".repeat(70000)
    val capped = AttachText.capped(long)
    check("truncate note", capped.contains("File truncated") && capped.length < 61000, "${capped.length}")
    check("short not truncated", AttachText.capped("abc") == "abc")

    // docx: real zip with word/document.xml
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { z ->
        z.putNextEntry(ZipEntry("word/document.xml"))
        z.write("<w:document><w:p><w:r><w:t>Clothing store master prompt</w:t></w:r></w:p><w:p><w:r><w:t>Header aur footer lazmi</w:t></w:r></w:p></w:document>".toByteArray())
        z.closeEntry()
    }
    val docx = AttachText.officeText("prompt.docx", baos.toByteArray()).orEmpty()
    check("docx text extracted", docx.contains("Clothing store master prompt") && docx.contains("Header aur footer"), docx)

    // PDF: FlateDecode stream with Tj operators
    val content = "BT /F1 12 Tf (NOIR ATELIER clothing) Tj (Size guide included) Tj ET"
    val comp = ByteArrayOutputStream()
    DeflaterOutputStream(comp).use { it.write(content.toByteArray(Charsets.ISO_8859_1)) }
    val pdf = ("%PDF-1.4\n1 0 obj<</Length " + comp.size() + "/Filter/FlateDecode>>stream\n").toByteArray(Charsets.ISO_8859_1) +
        comp.toByteArray() + "\nendstream endobj %%EOF".toByteArray(Charsets.ISO_8859_1)
    val pdfT = AttachText.pdfText(pdf)
    check("pdf text extracted", pdfT.contains("NOIR ATELIER") && pdfT.contains("Size guide"), pdfT)

    // Simulate the prompt the model receives for the screenshot case.
    val fileText = "MASTER PROMPT - build a clothing e-commerce website with header, footer, size guide"
    val prompt = (only?.body ?: "") + "\n\n[File " + (only?.names?.first() ?: "") + "]\n" + AttachText.capped(fileText)
    check("file text reaches prompt", prompt.contains("clothing e-commerce") && prompt.contains("Master prompt (2).txt"))

    println(if (failures == 0) "ALL PASS" else "$failures FAILURES")
    if (failures > 0) kotlin.system.exitProcess(1)
}
