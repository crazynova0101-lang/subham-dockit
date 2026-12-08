package com.dockit.app.core

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.math.ceil

/**
 * Renders HTML into PDF pages by laying it out in an off-screen WebView and drawing it page by
 * page into the [PdfBuilder]'s canvas. Before drawing, a small script pushes paragraphs, table rows
 * and images that would straddle a page boundary onto the next page.
 */
object HtmlRenderer {
    private const val CSS_DPI = 96f
    private const val PT_PER_INCH = 72f
    private const val MAX_PAGES = 500

    /**
     * @param slideMode every `.slide` element becomes exactly one page of [pageWidthPt] x [pageHeightPt].
     * @param allowNetwork let the page fetch remote images (only for user HTML files).
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun render(
        activity: Activity,
        html: String,
        builder: PdfBuilder,
        pageWidthPt: Int = builder.defaultWidth,
        pageHeightPt: Int = builder.defaultHeight,
        slideMode: Boolean = false,
        allowNetwork: Boolean = false,
    ) {
        val density = activity.resources.displayMetrics.density
        val cssWidth = pageWidthPt * CSS_DPI / PT_PER_INCH
        val cssPageHeight = pageHeightPt * CSS_DPI / PT_PER_INCH
        val viewWidth = (cssWidth * density).toInt()
        val pagePx = cssPageHeight * density

        val root = activity.window.decorView as ViewGroup
        val webView = WebView(activity)
        val holder = FrameLayout(activity)
        try {
            webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            webView.setBackgroundColor(Color.WHITE)
            webView.isVerticalScrollBarEnabled = false
            webView.settings.apply {
                javaScriptEnabled = true // needed for the pagination script only
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = !allowNetwork
                loadWithOverviewMode = false
                useWideViewPort = false
                textZoom = 100
            }
            // Keep the view attached (Chromium needs a window) but far outside the visible area.
            holder.translationX = -(viewWidth * 3f + 5000f)
            holder.addView(webView, FrameLayout.LayoutParams(viewWidth, pagePx.toInt()))
            root.addView(holder, ViewGroup.LayoutParams(viewWidth, pagePx.toInt()))

            val loaded = CompletableDeferred<Unit>()
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) { loaded.complete(Unit) }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val scheme = request?.url?.scheme
                    return if (!allowNetwork && scheme != "data") WebResourceResponse("text/plain", "utf-8", null) else null
                }
            }
            webView.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
            withTimeout(60_000) { loaded.await() }

            // Wait (max ~8s) for images and web fonts.
            for (attempt in 0 until 80) {
                val state = webView.eval(
                    "(function(){var im=document.images;for(var i=0;i<im.length;i++){if(!im[i].complete)return 'wait';}" +
                        "return (document.fonts&&document.fonts.status!=='loaded')?'wait':'ok';})()"
                )
                if (state.contains("ok")) break
                delay(100)
            }

            val script = if (slideMode) slideScript(cssPageHeight) else paginateScript(cssPageHeight)
            val cssHeight = webView.eval(script).trim('"').toFloatOrNull() ?: cssPageHeight
            val pages = ceil(cssHeight / cssPageHeight - 0.02f).toInt().coerceIn(1, MAX_PAGES)
            val totalPx = ceil(pages * pagePx).toInt()

            webView.layoutParams = FrameLayout.LayoutParams(viewWidth, totalPx)
            holder.layoutParams = holder.layoutParams.apply { height = totalPx }
            webView.measure(
                View.MeasureSpec.makeMeasureSpec(viewWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(totalPx, View.MeasureSpec.EXACTLY),
            )
            webView.layout(0, 0, viewWidth, totalPx)
            delay(400) // let Chromium produce a frame at the new size

            val scale = pageWidthPt / viewWidth.toFloat()
            for (i in 0 until pages) {
                builder.page(pageWidthPt, pageHeightPt) { c ->
                    c.drawColor(Color.WHITE)
                    c.scale(scale, scale)
                    c.translate(0f, -i * pagePx)
                    c.clipRect(0f, i * pagePx, viewWidth.toFloat(), (i + 1) * pagePx)
                    webView.draw(c)
                }
            }
        } finally {
            root.removeView(holder)
            holder.removeAllViews()
            webView.destroy()
        }
    }

    private suspend fun WebView.eval(js: String): String = suspendCancellableCoroutine { cont ->
        evaluateJavascript(js) { cont.resume(it ?: "") }
    }

    private fun paginateScript(pageH: Float) = """
        (function(H){
          var M = 28;
          document.body.style.padding = M + 'px 40px';
          var els = document.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,img,tr,blockquote,figure,pre,.li');
          for (var i = 0; i < els.length; i++) {
            var e = els[i];
            if (e.tagName !== 'TR' && e.closest('td,th')) continue;
            var r = e.getBoundingClientRect();
            var top = r.top + window.scrollY, h = r.height;
            if (h <= 0 || h > H - 2 * M) continue;
            var pageEnd = (Math.floor(top / H) + 1) * H;
            if (top + h > pageEnd - M) {
              var push = pageEnd - top + M;
              var sp = document.createElement(e.tagName === 'TR' ? 'tr' : 'div');
              sp.style.height = push + 'px';
              e.parentNode.insertBefore(sp, e);
            }
          }
          return Math.max(document.documentElement.scrollHeight, document.body.scrollHeight);
        })($pageH)
    """.trimIndent()

    private fun slideScript(pageH: Float) = """
        (function(H){
          document.body.style.padding = '0';
          var s = document.querySelectorAll('.slide');
          for (var i = 0; i < s.length; i++) {
            s[i].style.aspectRatio = 'auto';
            s[i].style.height = H + 'px';
            s[i].style.borderBottom = 'none';
          }
          return s.length * H;
        })($pageH)
    """.trimIndent()

    /** Opens the system print dialog (user can pick "Save as PDF") for the best possible fidelity. */
    private var printWebView: WebView? = null

    fun systemPrint(activity: Activity, html: String, jobName: String, landscape: Boolean) {
        val wv = WebView(activity)
        printWebView = wv // keep a reference until printing starts
        wv.settings.blockNetworkLoads = true
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val pm = activity.getSystemService(PrintManager::class.java)
                val attrs = PrintAttributes.Builder()
                    .setMediaSize(if (landscape) PrintAttributes.MediaSize.ISO_A4.asLandscape() else PrintAttributes.MediaSize.ISO_A4)
                    .build()
                pm.print(jobName, view.createPrintDocumentAdapter(jobName), attrs)
            }
        }
        wv.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
    }
}
