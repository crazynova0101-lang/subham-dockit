package com.dockit.app.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.dockit.app.R
import kotlin.math.abs

/**
 * A small draggable bubble drawn over other apps while recording: timer, pause/resume and stop.
 * Needs the "Display over other apps" permission. Plain Views are used because a Service has no
 * Compose lifecycle owner.
 */
class FloatingControls(
    private val context: Context,
    private val canPause: Boolean,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit,
    private val onStop: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private lateinit var timer: TextView
    private var pauseBtn: ImageButton? = null
    private var paused = false
    private var startedAt = SystemClock.elapsedRealtime()
    private var pausedTotal = 0L
    private var pausedAt = 0L

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    private val tick = object : Runnable {
        override fun run() {
            val now = if (paused) pausedAt else SystemClock.elapsedRealtime()
            val secs = ((now - startedAt - pausedTotal) / 1000).coerceAtLeast(0)
            timer.text = String.format(java.util.Locale.ROOT, "%02d:%02d", secs / 60, secs % 60)
            handler.postDelayed(this, 500)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bubble_bg)
            setPadding(dp(14), dp(6), dp(6), dp(6))
            elevation = dp(6).toFloat()
        }
        val dot = View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.RED) }
        }
        layout.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)))
        timer = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            text = "00:00"
            setPadding(dp(8), 0, dp(6), 0)
        }
        layout.addView(timer)

        fun button(icon: Int, desc: String, click: () -> Unit) = ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = desc
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { click() }
        }
        if (canPause) {
            pauseBtn = button(R.drawable.ic_pause, context.getString(R.string.rec_pause)) {
                if (paused) onResume() else onPause()
            }
            layout.addView(pauseBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        }
        layout.addView(button(R.drawable.ic_stop, context.getString(R.string.rec_stop)) { onStop() }, LinearLayout.LayoutParams(dp(40), dp(40)))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(120)
        }

        // Drag anywhere on the bubble (the buttons still receive taps).
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragging = false
        val dragListener = View.OnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; dragging = false; false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (dragging || abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        dragging = true
                        params.x = startX + dx.toInt(); params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(layout, params) }
                        true
                    } else false
                }
                MotionEvent.ACTION_UP -> { val was = dragging; dragging = false; if (!was) v.performClick(); was }
                else -> false
            }
        }
        layout.setOnTouchListener(dragListener)
        timer.setOnTouchListener(dragListener)
        dot.setOnTouchListener(dragListener)

        wm.addView(layout, params)
        root = layout
        startedAt = SystemClock.elapsedRealtime()
        handler.post(tick)
    }

    fun setPaused(p: Boolean) {
        if (p == paused) return
        if (p) pausedAt = SystemClock.elapsedRealtime() else pausedTotal += SystemClock.elapsedRealtime() - pausedAt
        paused = p
        pauseBtn?.setImageResource(if (p) R.drawable.ic_play else R.drawable.ic_pause)
    }

    fun remove() {
        handler.removeCallbacks(tick)
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }
}
