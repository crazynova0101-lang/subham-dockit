package com.dockit.app.pdftools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.TextPaint
import com.dockit.app.core.OutputStore
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

class WrongPasswordException : Exception("Wrong password")

enum class Corner { BOTTOM_RIGHT, BOTTOM_CENTER, BOTTOM_LEFT, TOP_RIGHT, TOP_CENTER, TOP_LEFT }
enum class NumberFormat(val pattern: String) { PLAIN("%d"), OF_TOTAL("%d / %d"), PAGE_OF("Page %d of %d") }
data class PageEdit(val sourceIndex: Int, val rotation: Int)

/**
 * PDF editing with PdfBox. Every function reads [input] and writes a new file in DocKit's PDF
 * folder (and publishes a public copy). Text stays selectable: pages are copied, not rasterised.
 */
object PdfTools {

    private fun load(file: File, password: String? = null): PDDocument = try {
        if (password.isNullOrEmpty()) PDDocument.load(file, MemoryUsageSetting.setupMixed(50L * 1024 * 1024))
        else PDDocument.load(file, password, MemoryUsageSetting.setupMixed(50L * 1024 * 1024))
    } catch (e: InvalidPasswordException) {
        throw WrongPasswordException()
    }

    fun pageCount(file: File, password: String? = null): Int = load(file, password).use { it.numberOfPages }

    fun isEncrypted(file: File): Boolean = try {
        PDDocument.load(file).use { it.isEncrypted }
    } catch (e: InvalidPasswordException) {
        true
    }

    private fun save(context: Context, doc: PDDocument, name: String): File {
        val out = OutputStore.newFile(context, OutputStore.Kind.PDF, name)
        doc.save(out)
        OutputStore.publish(context, out, OutputStore.Kind.PDF)
        return out
    }

    suspend fun merge(context: Context, inputs: List<File>, name: String, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val out = OutputStore.newFile(context, OutputStore.Kind.PDF, name)
        PDDocument().use { dest ->
            val merger = PDFMergerUtility()
            inputs.forEachIndexed { i, f ->
                coroutineContext.ensureActive()
                progress(i.toFloat() / inputs.size)
                load(f).use { src -> merger.appendDocument(dest, src) }
            }
            dest.save(out)
        }
        OutputStore.publish(context, out, OutputStore.Kind.PDF)
        out
    }

    /** One output file per range group. */
    suspend fun split(context: Context, input: File, groups: List<IntRange>, name: String): List<File> = withContext(Dispatchers.IO) {
        load(input).use { src ->
            groups.map { g ->
                coroutineContext.ensureActive()
                PDDocument().use { dest ->
                    for (p in g) dest.importPage(src.getPage(p))
                    val label = if (g.first == g.last) "p${g.first + 1}" else "p${g.first + 1}-${g.last + 1}"
                    save(context, dest, "${name}_$label")
                }
            }
        }
    }

    /** Pages in [pages] (0-based) copied into one new PDF, in that order. */
    suspend fun extract(context: Context, input: File, pages: List<Int>, name: String): File = withContext(Dispatchers.IO) {
        load(input).use { src ->
            PDDocument().use { dest ->
                for (p in pages) dest.importPage(src.getPage(p))
                save(context, dest, name)
            }
        }
    }

    /** Rebuilds the document with pages in the given order and extra rotation (deleted pages are simply omitted). */
    suspend fun organize(context: Context, input: File, edits: List<PageEdit>, name: String): File = withContext(Dispatchers.IO) {
        require(edits.isNotEmpty()) { "Keep at least one page" }
        load(input).use { src ->
            PDDocument().use { dest ->
                for (e in edits) {
                    val page = dest.importPage(src.getPage(e.sourceIndex))
                    page.rotation = ((page.rotation + e.rotation) % 360 + 360) % 360
                }
                save(context, dest, name)
            }
        }
    }

    /** Re-encodes embedded images as JPEG at [jpegQuality], downscaled to [maxDim]. */
    suspend fun compress(context: Context, input: File, maxDim: Int, jpegQuality: Int, name: String, progress: (Float) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            load(input).use { doc ->
                compressInPlace(doc, maxDim, jpegQuality, progress)
                save(context, doc, name)
            }
        }

    /** Compresses [file] and overwrites it (used after creating PDFs and scans). Returns the size saved. */
    suspend fun compressFile(file: File, maxDim: Int, jpegQuality: Int): Long = withContext(Dispatchers.IO) {
        val before = file.length()
        val tmp = File(file.parentFile, file.name + ".tmp")
        load(file).use { doc ->
            compressInPlace(doc, maxDim, jpegQuality) {}
            doc.save(tmp)
        }
        if (tmp.length() in 1 until before) { tmp.copyTo(file, overwrite = true) }
        tmp.delete()
        before - file.length()
    }

    private suspend fun compressInPlace(doc: PDDocument, maxDim: Int, jpegQuality: Int, progress: (Float) -> Unit) {
        val total = doc.numberOfPages
        doc.pages.forEachIndexed { index, page ->
            coroutineContext.ensureActive()
            progress(index.toFloat() / max(1, total))
            val res = page.resources ?: return@forEachIndexed
            for (key in res.xObjectNames.toList()) {
                val xo = runCatching { res.getXObject(key) }.getOrNull() as? PDImageXObject ?: continue
                if (xo.isStencil || xo.cosObject.containsKey(COSName.SMASK) || xo.cosObject.containsKey(COSName.MASK)) continue
                val bmp = runCatching { xo.image }.getOrNull() ?: continue
                val longest = max(bmp.width, bmp.height)
                val scaled = if (longest > maxDim) {
                    val s = maxDim.toFloat() / longest
                    Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * s).toInt()), max(1, (bmp.height * s).toInt()), true)
                } else bmp
                val opaque = if (scaled.hasAlpha()) {
                    val o = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
                    Canvas(o).apply { drawColor(Color.WHITE); drawBitmap(scaled, 0f, 0f, null) }
                    o
                } else scaled
                val jpeg = JPEGFactory.createFromImage(doc, opaque, jpegQuality / 100f)
                // Only replace when it actually got smaller.
                val oldLen = xo.cosObject.length
                if (oldLen <= 0 || jpeg.cosObject.length < oldLen) res.put(key, jpeg)
            }
        }
    }

    suspend fun protect(context: Context, input: File, userPassword: String, ownerPassword: String, allowPrint: Boolean, name: String): File =
        withContext(Dispatchers.IO) {
            require(userPassword.isNotEmpty()) { "Enter a password" }
            load(input).use { doc ->
                val perms = AccessPermission().apply {
                    setCanPrint(allowPrint)
                    setCanModify(false)
                    setCanExtractContent(false)
                }
                val policy = StandardProtectionPolicy(ownerPassword.ifEmpty { userPassword + "#owner" }, userPassword, perms)
                policy.encryptionKeyLength = 128
                doc.protect(policy)
                save(context, doc, name)
            }
        }

    suspend fun unlock(context: Context, input: File, password: String, name: String): File = withContext(Dispatchers.IO) {
        load(input, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            save(context, doc, name)
        }
    }

    /** Decrypts into a temp file (for the viewer). */
    suspend fun decryptToCache(context: Context, input: File, password: String): File = withContext(Dispatchers.IO) {
        load(input, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            val out = File.createTempFile("view_", ".pdf", context.cacheDir)
            doc.save(out)
            out
        }
    }

    /** Draws [text] as a semi-transparent image across the centre of every page (any language works). */
    suspend fun watermark(context: Context, input: File, text: String, opacity: Float, angleDeg: Float, color: Int, name: String): File =
        withContext(Dispatchers.IO) {
            require(text.isNotBlank()) { "Enter watermark text" }
            val bmp = textBitmap(text, color)
            load(input).use { doc ->
                val img = LosslessFactory.createFromImage(doc, bmp)
                val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = opacity; strokingAlphaConstant = opacity }
                for (page in doc.pages) {
                    coroutineContext.ensureActive()
                    val box = page.cropBox
                    val w = box.width * 0.7f
                    val h = w * bmp.height / bmp.width
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        cs.saveGraphicsState()
                        cs.setGraphicsStateParameters(gs)
                        val m = Matrix.getRotateInstance(Math.toRadians(angleDeg.toDouble()),
                            box.lowerLeftX + box.width / 2, box.lowerLeftY + box.height / 2)
                        m.translate(-w / 2, -h / 2)
                        m.scale(w, h)
                        cs.drawImage(img, m)
                        cs.restoreGraphicsState()
                    }
                }
                save(context, doc, name)
            }
        }

    private fun textBitmap(text: String, color: Int): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 160f
            isFakeBoldText = true
        }
        val w = max(1, paint.measureText(text).toInt() + 40)
        val fm = paint.fontMetrics
        val h = max(1, (fm.descent - fm.ascent).toInt() + 40)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawText(text, 20f, 20f - fm.ascent, paint)
        return bmp
    }

    suspend fun pageNumbers(context: Context, input: File, corner: Corner, format: NumberFormat, startAt: Int, fontSize: Float, name: String): File =
        withContext(Dispatchers.IO) {
            load(input).use { doc ->
                val total = doc.numberOfPages
                val font = PDType1Font.HELVETICA
                doc.pages.forEachIndexed { i, page ->
                    coroutineContext.ensureActive()
                    val label = if (format == NumberFormat.PLAIN) String.format(java.util.Locale.ROOT, format.pattern, i + startAt)
                    else String.format(java.util.Locale.ROOT, format.pattern, i + startAt, total + startAt - 1)
                    val tw = font.getStringWidth(label) / 1000f * fontSize
                    val box = page.cropBox
                    val margin = 24f
                    val x = when (corner) {
                        Corner.BOTTOM_LEFT, Corner.TOP_LEFT -> box.lowerLeftX + margin
                        Corner.BOTTOM_CENTER, Corner.TOP_CENTER -> box.lowerLeftX + (box.width - tw) / 2
                        else -> box.upperRightX - margin - tw
                    }
                    val y = when (corner) {
                        Corner.TOP_LEFT, Corner.TOP_CENTER, Corner.TOP_RIGHT -> box.upperRightY - margin - fontSize
                        else -> box.lowerLeftY + margin
                    }
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        cs.beginText()
                        cs.setFont(font, fontSize)
                        cs.setNonStrokingColor(0.2f, 0.2f, 0.2f)
                        cs.newLineAtOffset(x, y)
                        cs.showText(label)
                        cs.endText()
                    }
                }
                save(context, doc, name)
            }
        }

    /** Stamps [signature] on [pages] (0-based) at [corner]; [widthFraction] of the page width. */
    suspend fun sign(context: Context, input: File, signature: Bitmap, pages: List<Int>, corner: Corner, widthFraction: Float, name: String): File =
        withContext(Dispatchers.IO) {
            load(input).use { doc ->
                val img = LosslessFactory.createFromImage(doc, signature)
                for (p in pages) {
                    val page: PDPage = doc.getPage(p)
                    val box = page.cropBox
                    val w = box.width * widthFraction
                    val h = w * signature.height / signature.width
                    val margin = 28f
                    val x = when (corner) {
                        Corner.BOTTOM_LEFT, Corner.TOP_LEFT -> box.lowerLeftX + margin
                        Corner.BOTTOM_CENTER, Corner.TOP_CENTER -> box.lowerLeftX + (box.width - w) / 2
                        else -> box.upperRightX - margin - w
                    }
                    val y = when (corner) {
                        Corner.TOP_LEFT, Corner.TOP_CENTER, Corner.TOP_RIGHT -> box.upperRightY - margin - h
                        else -> box.lowerLeftY + margin
                    }
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        cs.drawImage(img, x, y, w, h)
                    }
                }
                save(context, doc, name)
            }
        }

    /** Renders every page to JPEG (Pictures/DocKit). */
    suspend fun toImages(context: Context, input: File, dpi: Int, name: String, progress: (Float) -> Unit): List<File> = withContext(Dispatchers.IO) {
        val out = ArrayList<File>()
        ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                for (i in 0 until r.pageCount) {
                    coroutineContext.ensureActive()
                    progress(i.toFloat() / r.pageCount)
                    r.openPage(i).use { page ->
                        val scale = min(dpi / 72f, 4000f / max(page.width, page.height))
                        val bmp = Bitmap.createBitmap(max(1, (page.width * scale).toInt()), max(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val f = OutputStore.newFile(context, OutputStore.Kind.IMAGE, "${name}_${i + 1}")
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                        bmp.recycle()
                        OutputStore.publish(context, f, OutputStore.Kind.IMAGE)
                        out.add(f)
                    }
                }
            }
        }
        out
    }
}
