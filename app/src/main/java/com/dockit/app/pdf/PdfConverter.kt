package com.dockit.app.pdf

import android.app.Activity
import com.dockit.app.core.Bitmaps
import com.dockit.app.core.HtmlRenderer
import com.dockit.app.core.PageSize
import com.dockit.app.core.PdfBuilder
import com.dockit.convert.DocxToHtml
import com.dockit.convert.HtmlTemplate
import com.dockit.convert.PptxToHtml
import com.dockit.convert.XlsxToHtml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.Charset
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** Converts a list of input files (any supported type) into one PDF. */
class PdfConverter(
    private val activity: Activity,
    private val pageSize: PageSize,
    private val imageMaxDim: Int = 2200,
    private val cloudKey: String? = null,
) {
    /** [progress] receives the file currently being processed and the overall fraction done. */
    suspend fun convert(inputs: List<InputFile>, out: File, progress: (String, Float) -> Unit) {
        // A single file converted online: keep CloudConvert's vector PDF as-is.
        if (inputs.size == 1 && useOnline(inputs[0])) {
            progress(inputs[0].name, 0f)
            online(inputs[0], out)
            return
        }
        // A single PDF "converted" to PDF: just copy it.
        if (inputs.size == 1 && inputs[0].kind == InputKind.PDF) {
            progress(inputs[0].name, 0f)
            withContext(Dispatchers.IO) {
                activity.contentResolver.openInputStream(inputs[0].uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
            }
            return
        }
        PdfBuilder(pageSize).use { builder ->
            for ((i, input) in inputs.withIndex()) {
                coroutineContext.ensureActive()
                progress(input.name, i.toFloat() / inputs.size)
                addToBuilder(input, builder)
            }
            progress(inputs.last().name, 1f)
            withContext(Dispatchers.IO) { builder.writeTo(out) }
        }
    }

    private fun useOnline(input: InputFile): Boolean =
        !cloudKey.isNullOrBlank() && input.kind != InputKind.IMAGE && input.kind != InputKind.PDF && input.kind != InputKind.TEXT

    private suspend fun readBytes(input: InputFile): ByteArray = withContext(Dispatchers.IO) {
        activity.contentResolver.openInputStream(input.uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Cannot read ${input.name}")
    }

    private suspend fun online(input: InputFile, out: File) {
        CloudConvertClient(cloudKey!!).convertToPdf(readBytes(input), input.name, out)
    }

    private suspend fun addToBuilder(input: InputFile, builder: PdfBuilder) {
        if (useOnline(input)) {
            val tmp = File.createTempFile("cc", ".pdf", activity.cacheDir)
            try {
                online(input, tmp)
                withContext(Dispatchers.Default) { builder.addPdf(tmp) }
            } finally {
                tmp.delete()
            }
            return
        }
        val title = input.name.substringBeforeLast('.')
        when (input.kind) {
            InputKind.IMAGE -> {
                val bmp = withContext(Dispatchers.IO) { Bitmaps.rotate(Bitmaps.decode(activity, input.uri, imageMaxDim), input.rotation) }
                builder.addImage(bmp)
                bmp.recycle()
            }
            InputKind.TEXT -> builder.addText(decodeText(readBytes(input)))
            InputKind.HTML -> HtmlRenderer.render(activity, decodeText(readBytes(input)), builder, allowNetwork = true)
            InputKind.DOCX -> {
                val html = withContext(Dispatchers.Default) { DocxToHtml.convert(readBytes(input).inputStream(), title) }
                HtmlRenderer.render(activity, html, builder)
            }
            InputKind.XLSX -> {
                val html = withContext(Dispatchers.Default) { XlsxToHtml.convert(readBytes(input).inputStream(), title) }
                // Spreadsheets are usually wide: use landscape pages.
                HtmlRenderer.render(activity, html, builder, builder.defaultHeight, builder.defaultWidth)
            }
            InputKind.PPTX -> {
                val result = withContext(Dispatchers.Default) { PptxToHtml.convert(readBytes(input).inputStream(), title) }
                val w = 842
                val h = (w * result.heightEmu / result.widthEmu).toInt()
                HtmlRenderer.render(activity, result.html, builder, w, h, slideMode = true)
            }
            InputKind.PDF -> withContext(Dispatchers.Default) {
                val tmp = File.createTempFile("in", ".pdf", activity.cacheDir)
                try {
                    activity.contentResolver.openInputStream(input.uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                    builder.addPdf(tmp)
                } finally {
                    tmp.delete()
                }
            }
            InputKind.OTHER_OFFICE, InputKind.UNKNOWN -> throw UnsupportedInputException(input.name)
        }
    }

    /** Builds the HTML used for "Print / Save via system", or null if this file type has no HTML form. */
    suspend fun htmlFor(input: InputFile): Pair<String, Boolean>? {
        val title = input.name.substringBeforeLast('.')
        return withContext(Dispatchers.Default) {
            when (input.kind) {
                InputKind.DOCX -> DocxToHtml.convert(readBytes(input).inputStream(), title) to false
                InputKind.XLSX -> XlsxToHtml.convert(readBytes(input).inputStream(), title) to true
                InputKind.PPTX -> PptxToHtml.convert(readBytes(input).inputStream(), title).let { it.html to it.landscape }
                InputKind.HTML -> decodeText(readBytes(input)) to false
                InputKind.TEXT -> HtmlTemplate.fromPlainText(title, decodeText(readBytes(input))) to false
                else -> null
            }
        }
    }

    private fun decodeText(bytes: ByteArray): String {
        // UTF-8 (with/without BOM) or UTF-16 with BOM; fall back to Windows-1252.
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE).drop(1)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE).drop(1)
        val decoder = Charsets.UTF_8.newDecoder()
        return try {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("﻿")
        } catch (e: java.nio.charset.CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }
}

class UnsupportedInputException(val fileName: String) : Exception("Unsupported: $fileName")
