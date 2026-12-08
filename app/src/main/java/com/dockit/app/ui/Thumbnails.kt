package com.dockit.app.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.dockit.app.core.OutputStore
import com.dockit.app.core.PdfPageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Thumbs {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun key(f: File) = "${f.absolutePath}:${f.lastModified()}:${f.length()}"

    suspend fun load(file: File, sizePx: Int = 240): Bitmap? {
        cache.get(key(file))?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                when (OutputStore.kindOf(file)) {
                    OutputStore.Kind.PDF -> PdfPageLoader(file).use { it.render(0, sizePx) }
                    OutputStore.Kind.VIDEO -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ThumbnailUtils.createVideoThumbnail(file, Size(sizePx, sizePx), null)
                    } else {
                        MediaMetadataRetriever().run {
                            try { setDataSource(file.absolutePath); getFrameAtTime(0) } finally { release() }
                        }
                    }
                    OutputStore.Kind.IMAGE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ThumbnailUtils.createImageThumbnail(file, Size(sizePx, sizePx), null)
                    } else null
                    else -> null
                }
            }.getOrNull()
        }
        if (bmp != null) cache.put(key(file), bmp)
        return bmp
    }
}

@Composable
fun FileThumb(file: File, modifier: Modifier = Modifier) {
    val bmp by produceState<Bitmap?>(null, file.absolutePath, file.lastModified()) { value = Thumbs.load(file) }
    val kind = OutputStore.kindOf(file)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (kind == OutputStore.Kind.VIDEO) Icon(Icons.Default.PlayCircle, null, tint = Color.White)
        } else {
            Icon(
                when (kind) {
                    OutputStore.Kind.PDF -> Icons.Default.PictureAsPdf
                    OutputStore.Kind.VIDEO -> Icons.Default.Videocam
                    OutputStore.Kind.IMAGE -> Icons.Default.Image
                    else -> Icons.Default.Description
                },
                null, tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
