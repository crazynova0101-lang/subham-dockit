package com.dockit.app.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dockit.app.R
import com.dockit.app.core.PdfPageLoader
import com.dockit.app.core.Share
import com.dockit.app.pdftools.PasswordField
import com.dockit.app.pdftools.PdfTools
import com.dockit.app.pdftools.WrongPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** In-app PDF viewer: scroll, pinch to zoom (two fingers), password-protected files supported. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(path: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    val scope = rememberCoroutineScope()
    var loader by remember { mutableStateOf<PdfPageLoader?>(null) }
    var needPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    val msgWrongPw = stringResource(R.string.wrong_password)

    LaunchedEffect(path) {
        val l = withContext(Dispatchers.IO) { runCatching { PdfPageLoader(file) } }
        l.onSuccess { loader = it }.onFailure {
            if (it is SecurityException || withContext(Dispatchers.IO) { PdfTools.isEncrypted(file) }) needPassword = true
            else error = it.message ?: it.javaClass.simpleName
        }
    }
    DisposableEffect(Unit) { onDispose { loader?.close() } }

    val listState = rememberLazyListState()
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        loader?.let { Text("${listState.firstVisibleItemIndex + 1} / ${it.pageCount}", style = MaterialTheme.typography.labelMedium) }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { Share.send(context, file) }) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
                    IconButton(onClick = { Share.open(context, file) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.open_external)) }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            val l = loader
            when {
                needPassword -> Column(Modifier.padding(24.dp).align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.pdf_is_encrypted_view), style = MaterialTheme.typography.titleMedium)
                    PasswordField(password, { password = it }, stringResource(R.string.password))
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = {
                        scope.launch {
                            try {
                                val dec = PdfTools.decryptToCache(context, file, password)
                                loader = withContext(Dispatchers.IO) { PdfPageLoader(dec) }
                                needPassword = false; error = null
                            } catch (e: WrongPasswordException) { error = msgWrongPw } catch (e: Exception) { error = e.message }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.open)) }
                }
                error != null && l == null -> Text(error!!, Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                l == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> BoxWithConstraints(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        // Two-finger pinch/pan only; one-finger drags fall through to the list's scrolling.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    scale = (scale * zoom).coerceIn(1f, 5f)
                                    val maxX = (size.width * (scale - 1)) / 2
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            if (scale <= 1.01f) { scale = 1f; offsetX = 0f }
                        }
                    },
                ) {
                    val widthPx = with(LocalDensity.current) { maxWidth.toPx() }.toInt()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX },
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                    ) {
                        items(l.pageCount) { index -> PageItem(l, index, widthPx) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageItem(loader: PdfPageLoader, index: Int, widthPx: Int) {
    val ratio by produceState(0.7071f, loader, index) {
        value = runCatching { loader.pageSize(index).let { it.first.toFloat() / it.second } }.getOrDefault(0.7071f)
    }
    // Render at up to 2x screen width so zooming stays sharp.
    val bmp by produceState<Bitmap?>(null, loader, index) { value = loader.render(index, (widthPx * 1.6f).toInt().coerceAtMost(2400)) }
    Surface(shadowElevation = 2.dp, shape = RoundedCornerShape(4.dp), color = Color.White) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
            val b = bmp
            if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize())
            else CircularProgressIndicator()
        }
    }
}
