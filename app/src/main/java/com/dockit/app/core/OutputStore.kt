package com.dockit.app.core

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where DocKit keeps its output: app-private folders (listed in Files) + a public copy (Android 10+). */
object OutputStore {
    enum class Kind(val dir: String, val ext: String, val mime: String) {
        PDF("pdf", "pdf", "application/pdf"),
        VIDEO("video", "mp4", "video/mp4"),
        TEXT("text", "txt", "text/plain"),
        IMAGE("image", "jpg", "image/jpeg"),
    }

    fun dir(context: Context, kind: Kind): File =
        File(context.filesDir, "output/${kind.dir}").apply { mkdirs() }

    fun timestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /** A new, non-existing file for [kind]; [baseName] is sanitised. */
    fun newFile(context: Context, kind: Kind, baseName: String? = null): File {
        val clean = baseName?.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_")?.trim()?.removeSuffix(".${kind.ext}")
            ?.takeIf { it.isNotBlank() } ?: "DocKit_${timestamp()}"
        val dir = dir(context, kind)
        var f = File(dir, "$clean.${kind.ext}")
        var i = 2
        while (f.exists()) f = File(dir, "$clean ($i).${kind.ext}").also { i++ }
        return f
    }

    fun list(context: Context): List<File> =
        Kind.entries.flatMap { dir(context, it).listFiles()?.toList().orEmpty() }
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }

    fun kindOf(file: File): Kind? = Kind.entries.firstOrNull { file.extension.equals(it.ext, true) }

    /** Renames [file] in place, keeping its extension. Returns the new file or null on failure. */
    fun rename(file: File, newBase: String): File? {
        val clean = newBase.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim()
        if (clean.isEmpty()) return null
        val target = File(file.parentFile, "$clean.${file.extension}")
        if (target.exists()) return null
        return if (file.renameTo(target)) target else null
    }

    fun totalSize(context: Context): Long = list(context).sumOf { it.length() }

    /** Copies a content Uri into the cache so libraries that need a real file can read it. */
    fun copyToCache(context: Context, uri: android.net.Uri, suffix: String = ".pdf"): File {
        val f = File.createTempFile("in_", suffix, context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
            ?: throw java.io.IOException("Cannot read file")
        return f
    }

    /** Copies [file] to Documents/DocKit or Movies/DocKit so it is visible in other apps. Best-effort. */
    fun publish(context: Context, file: File, kind: Kind) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val resolver = context.contentResolver
            val (collection, relPath) = when (kind) {
                Kind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/DocKit"
                Kind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/DocKit"
                else -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_DOCUMENTS}/DocKit"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, kind.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            Log.w("OutputStore", "publish failed", e)
        }
    }
}
