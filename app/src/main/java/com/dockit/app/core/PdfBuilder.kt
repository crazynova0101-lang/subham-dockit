package com.dockit.app.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import kotlin.math.min

/** Thin wrapper around [PdfDocument] that knows how to add images, plain text and other PDFs. */
class PdfBuilder(val pageSize: PageSize) : AutoCloseable {
    private val doc = PdfDocument()
    var pageCount = 0
        private set

    val defaultWidth get() = if (pageSize == PageSize.FIT) PageSize.A4.widthPt else pageSize.widthPt
    val defaultHeight get() = if (pageSize == PageSize.FIT) PageSize.A4.heightPt else pageSize.heightPt

    inline fun page(width: Int, height: Int, draw: (Canvas) -> Unit) {
        val p = startPage(width, height)
        try {
            draw(p.canvas)
        } finally {
            finishPage(p)
        }
    }

    fun startPage(width: Int, height: Int): PdfDocument.Page {
        pageCount++
        return doc.startPage(PdfDocument.PageInfo.Builder(width, height, pageCount).create())
    }

    fun finishPage(p: PdfDocument.Page) = doc.finishPage(p)

    /**
     * Adds [bitmap] as one page. With [PageSize.FIT] the page takes the image's aspect ratio;
     * otherwise the page is rotated to match the image orientation and the image is centred.
     * Returns the rectangle (page coordinates) where the image was drawn.
     */
    fun addImage(bitmap: Bitmap, margin: Float = 18f, onTop: ((Canvas, RectF) -> Unit)? = null): RectF {
        val landscape = bitmap.width > bitmap.height
        val (w, h) = if (pageSize == PageSize.FIT) {
            val longSide = 842f
            val s = longSide / maxOf(bitmap.width, bitmap.height)
            (bitmap.width * s).toInt().coerceAtLeast(1) to (bitmap.height * s).toInt().coerceAtLeast(1)
        } else if (landscape) pageSize.heightPt to pageSize.widthPt else pageSize.widthPt to pageSize.heightPt
        val m = if (pageSize == PageSize.FIT) 0f else margin
        val scale = min((w - 2 * m) / bitmap.width, (h - 2 * m) / bitmap.height)
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val dst = RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
        page(w, h) { c ->
            c.drawColor(Color.WHITE)
            c.drawBitmap(bitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            onTop?.invoke(c, dst)
        }
        return dst
    }

    /** Paginates plain text onto pages with 48pt margins. */
    fun addText(text: String, textSizePt: Float = 11f) {
        val w = defaultWidth
        val h = defaultHeight
        val margin = 48
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = textSizePt }
        val contentW = w - 2 * margin
        val contentH = h - 2 * margin
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.15f)
            .build()
        var line = 0
        if (layout.lineCount == 0) { page(w, h) { it.drawColor(Color.WHITE) }; return }
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var last = line
            while (last + 1 < layout.lineCount && layout.getLineBottom(last + 1) - top <= contentH) last++
            val bottom = layout.getLineBottom(last)
            page(w, h) { c ->
                c.drawColor(Color.WHITE)
                c.save()
                c.translate(margin.toFloat(), (margin - top).toFloat())
                c.clipRect(0, top, contentW, bottom)
                layout.draw(c)
                c.restore()
            }
            line = last + 1
        }
    }

    /** Appends every page of an existing PDF (rasterised at ~150 dpi, as Android cannot copy PDF pages). */
    fun addPdf(file: File, onPage: ((Int, Int) -> Unit)? = null) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    onPage?.invoke(i + 1, renderer.pageCount)
                    renderer.openPage(i).use { src ->
                        val scale = min(2.1f, 2400f / maxOf(src.width, src.height))
                        val bmp = Bitmap.createBitmap((src.width * scale).toInt().coerceAtLeast(1),
                            (src.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        src.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        page(src.width, src.height) { c ->
                            c.drawBitmap(bmp, null, RectF(0f, 0f, src.width.toFloat(), src.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                        }
                        bmp.recycle()
                    }
                }
            }
        }
    }

    fun writeTo(file: File) {
        if (pageCount == 0) throw IllegalStateException("Nothing to save – no pages were created")
        file.outputStream().use { doc.writeTo(it) }
    }

    override fun close() = doc.close()
}
