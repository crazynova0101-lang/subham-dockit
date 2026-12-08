package com.dockit.app.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

enum class InputKind { IMAGE, TEXT, HTML, DOCX, XLSX, PPTX, PDF, OTHER_OFFICE, UNKNOWN }

data class InputFile(val uri: Uri, val name: String, val size: Long, val kind: InputKind, val rotation: Int = 0) {
    /** True when only the online converter can handle this file. */
    val needsOnline get() = kind == InputKind.OTHER_OFFICE || kind == InputKind.UNKNOWN

    companion object {
        private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        private val TEXT_EXT = setOf("txt", "csv", "md", "log", "json", "xml", "kt", "java", "py", "js", "srt")
        private val OTHER_OFFICE_EXT = setOf("doc", "xls", "ppt", "odt", "ods", "odp", "rtf", "pages", "numbers", "key", "epub", "xps")

        fun from(context: Context, uri: Uri): InputFile {
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            var size = -1L
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.let { name = it }
                            if (!c.isNull(1)) size = c.getLong(1)
                        }
                    }
            }
            val mime = context.contentResolver.getType(uri) ?: ""
            return InputFile(uri, name, size, detect(name, mime))
        }

        fun detect(name: String, mime: String): InputKind {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                ext == "pdf" || mime == "application/pdf" -> InputKind.PDF
                ext == "docx" || mime.contains("wordprocessingml") -> InputKind.DOCX
                ext == "xlsx" || mime.contains("spreadsheetml") -> InputKind.XLSX
                ext == "pptx" || mime.contains("presentationml") -> InputKind.PPTX
                ext == "html" || ext == "htm" || mime == "text/html" -> InputKind.HTML
                ext in IMAGE_EXT || mime.startsWith("image/") -> InputKind.IMAGE
                ext in TEXT_EXT || mime.startsWith("text/") -> InputKind.TEXT
                ext in OTHER_OFFICE_EXT || mime.contains("msword") || mime.contains("ms-excel") ||
                    mime.contains("ms-powerpoint") || mime.contains("opendocument") -> InputKind.OTHER_OFFICE
                else -> InputKind.UNKNOWN
            }
        }
    }
}
