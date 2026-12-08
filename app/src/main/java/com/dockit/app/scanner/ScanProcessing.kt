package com.dockit.app.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.tasks.await

enum class ScanFilter { ORIGINAL, GRAY, BW, ENHANCE }

object ScanProcessing {

    /** Returns a new bitmap with [filter] applied (or the same bitmap for ORIGINAL). */
    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return src
        val m = ColorMatrix()
        when (filter) {
            ScanFilter.GRAY -> m.setSaturation(0f)
            ScanFilter.BW -> {
                m.setSaturation(0f)
                m.postConcat(contrast(3.2f, 25f))
            }
            ScanFilter.ENHANCE -> {
                m.setSaturation(1.25f)
                m.postConcat(contrast(1.35f, 12f))
            }
            ScanFilter.ORIGINAL -> {}
        }
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
        return out
    }

    /** out = (in - 128) * c + 128 + brightness */
    private fun contrast(c: Float, brightness: Float): ColorMatrix {
        val t = 128f * (1 - c) + brightness
        return ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, t,
            0f, c, 0f, 0f, t,
            0f, 0f, c, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        ))
    }

    /** Devanagari recognizer also reads Latin script, so Hindi + English both work. */
    private val recognizer by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }

    suspend fun recognize(bitmap: Bitmap): Text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()

    /**
     * Draws an almost-invisible text layer over the page image so the PDF becomes searchable and
     * selectable. [dst] is where the image (of [imgW] x [imgH] px) was drawn on the page.
     */
    fun drawTextLayer(canvas: Canvas, dst: RectF, imgW: Int, imgH: Int, text: Text) {
        val sx = dst.width() / imgW
        val sy = dst.height() / imgH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(1, 0, 0, 0) }
        for (block in text.textBlocks) for (line in block.lines) {
            val box = line.boundingBox ?: continue
            val h = box.height() * sy
            if (h <= 1f || line.text.isBlank()) continue
            paint.textScaleX = 1f
            paint.textSize = h * 0.8f
            val measured = paint.measureText(line.text)
            if (measured > 0) paint.textScaleX = (box.width() * sx) / measured
            canvas.drawText(line.text, dst.left + box.left * sx, dst.top + box.bottom * sy - h * 0.2f, paint)
        }
    }
}
