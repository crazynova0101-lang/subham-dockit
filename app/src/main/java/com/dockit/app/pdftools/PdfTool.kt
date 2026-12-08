package com.dockit.app.pdftools

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.dockit.app.R

enum class PdfTool(val title: Int, val desc: Int, val icon: ImageVector, val color: Color) {
    MERGE(R.string.tool_merge, R.string.tool_merge_desc, Icons.Default.MergeType, Color(0xFF8E44AD)),
    SPLIT(R.string.tool_split, R.string.tool_split_desc, Icons.Default.CallSplit, Color(0xFF00897B)),
    ORGANIZE(R.string.tool_organize, R.string.tool_organize_desc, Icons.Default.GridView, Color(0xFF3949AB)),
    COMPRESS(R.string.tool_compress, R.string.tool_compress_desc, Icons.Default.Compress, Color(0xFFE8710A)),
    PROTECT(R.string.tool_protect, R.string.tool_protect_desc, Icons.Default.Lock, Color(0xFFC62828)),
    UNLOCK(R.string.tool_unlock, R.string.tool_unlock_desc, Icons.Default.LockOpen, Color(0xFF2E7D32)),
    WATERMARK(R.string.tool_watermark, R.string.tool_watermark_desc, Icons.Default.WaterDrop, Color(0xFF0277BD)),
    PAGE_NUMBERS(R.string.tool_numbers, R.string.tool_numbers_desc, Icons.Default.FormatListNumbered, Color(0xFF6D4C41)),
    SIGN(R.string.tool_sign, R.string.tool_sign_desc, Icons.Default.Draw, Color(0xFF283593)),
    TO_IMAGES(R.string.tool_images, R.string.tool_images_desc, Icons.Default.Image, Color(0xFFAD1457)),
}

/** A PDF the user picked, copied into the cache so PdfBox/PdfRenderer can read it. */
data class PickedPdf(val name: String, val file: java.io.File, val pages: Int, val encrypted: Boolean)
