package com.bilimusic.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.bilimusic.R

class FloatLyricService : Service() {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set
        private var mainView: View? = null
        private var lpHolder: WindowManager.LayoutParams? = null
        private var handler: Handler? = null
        private var titleView: TextView? = null
        private var frameView: LinearLayout? = null
        // 当前句字号（sp）与下标
        private var currentFontSize = 16f
        private var currentLyricIndex = 0
        // 控制面板窗口
        private var controlView: View? = null
        private var controlLp: WindowManager.LayoutParams? = null
        // 最近一次歌词行文本，用于字号/尺寸变化时重建
        private var lastLines: List<String> = emptyList()

        fun launch(context: Context) {
            context.startService(Intent(context, FloatLyricService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatLyricService::class.java))
        }

        // lines: 附近歌词行（含当前行），currentIndex 为其在 lines 中的下标
        fun update(title: String, lines: List<String>, currentIndex: Int) {
            handler?.post {
                currentLyricIndex = currentIndex
                lastLines = lines
                titleView?.text = title
                val frame = frameView ?: return@post
                if (lines.isEmpty()) {
                    frame.removeAllViews()
                    addRow(frame, "暂无歌词", false)
                    return@post
                }
                rebuildStatic(frame, lines, currentIndex)
            }
        }

        // 静态重建歌词：不带动画，直接显示
        private fun rebuildStatic(frame: LinearLayout, lines: List<String>, current: Int) {
            frame.removeAllViews()
            lines.forEachIndexed { i, text ->
                addRow(frame, text, i == current)
            }
        }

        private fun addRow(frame: LinearLayout, text: String, isCurrent: Boolean) {
            val tv = TextView(frame.context)
            tv.text = text
            tv.setTextColor(if (isCurrent) 0xFFFF69F0AE.toInt() else 0xFFE6FFFFFF.toInt())
            tv.textSize = if (isCurrent) currentFontSize else currentFontSize * 0.8f
            tv.maxLines = 1
            tv.maxWidth = dp(frame.context, 400)
            tv.setPadding(0, 2, 0, 2)
            frame.addView(tv)
        }

        // 重建歌词以应用新字号
        private fun rebuildLyrics() {
            val frame = frameView ?: return
            if (lastLines.isNotEmpty()) {
                rebuildStatic(frame, lastLines, currentLyricIndex)
            }
        }

        private fun dp(context: Context, value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()
    }

    private lateinit var wm: WindowManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler = Handler(Looper.getMainLooper())
        if (lpHolder == null) showOverlay()
        isRunning = true
        return START_STICKY
    }

    private fun showOverlay() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = LayoutInflater.from(this).inflate(R.layout.float_lyric_overlay, null)
        mainView = view
        titleView = view.findViewById(R.id.floatLyricTitle)
        frameView = view.findViewById(R.id.floatLyricFrame)
        val hint = view.findViewById<TextView>(R.id.floatLyricHint)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 260
        }
        lpHolder = lp

        var downX = 0f
        var downY = 0f
        var startLpX = 0
        var startLpY = 0
        var dragging = false

        // 长按打开控制面板
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                openControlPanel()
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                stopSelf()
                return true
            }
        })

        view.setOnTouchListener { v, event ->
            gd.onTouchEvent(event)
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startLpX = lp.x
                    startLpY = lp.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) dragging = true
                    if (dragging) {
                        lp.x = startLpX + dx.toInt()
                        lp.y = startLpY + dy.toInt()
                        wm.updateViewLayout(v, lp)
                    }
                    true
                }
                else -> true
            }
        }

        wm.addView(view, lp)
        isRunning = true
        handler?.postDelayed({
            hint.visibility = View.GONE
        }, 3000)
    }

    // 打开控制面板
    private fun openControlPanel() {
        if (controlView != null) { closeControlPanel(); return }
        val panel = LayoutInflater.from(this).inflate(R.layout.float_lyric_control, null)
        controlView = panel

        val widthSeek = panel.findViewById<SeekBar>(R.id.ctlWidthSeek)
        val heightSeek = panel.findViewById<SeekBar>(R.id.ctlHeightSeek)
        val fontSeek = panel.findViewById<SeekBar>(R.id.ctlFontSeek)
        val closeBtn = panel.findViewById<TextView>(R.id.ctlCloseBtn)

        // 读取当前尺寸/字号到滑杆（默认值）
        val curW = if (lpHolder?.width == WindowManager.LayoutParams.WRAP_CONTENT) mainView?.width ?: 300 else lpHolder?.width ?: 300
        val curH = if (lpHolder?.height == WindowManager.LayoutParams.WRAP_CONTENT) mainView?.height ?: 200 else lpHolder?.height ?: 200
        val curFont = currentFontSize

        widthSeek.max = dp(this, 500)
        widthSeek.progress = curW.coerceAtMost(dp(this, 500))
        heightSeek.max = dp(this, 500)
        heightSeek.progress = curH.coerceAtMost(dp(this, 500))
        fontSeek.max = 30
        fontSeek.progress = (curFont - 10f).toInt().coerceIn(0, 30)

        widthSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) { lpWidth = p; applySize() }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        heightSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) { lpHeight = p; applySize() }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        fontSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    currentFontSize = 10f + p
                    rebuildLyrics()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        closeBtn.setOnClickListener { closeControlPanel() }

        val clp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (lpHolder?.x ?: 0) + dp(this@FloatLyricService, 40)
            y = (lpHolder?.y ?: 0) + dp(this@FloatLyricService, 40)
        }
        controlLp = clp
        wm.addView(panel, clp)
    }

    // 控制面板记录的宽高（dp 转 px 前的逻辑值，直接以 px 存储）
    private var lpWidth = 0
    private var lpHeight = 0

    // 应用控制面板设置的宽高到悬浮窗
    private fun applySize() {
        val view = mainView ?: return
        val lp = lpHolder ?: return
        if (lpWidth > 0) lp.width = lpWidth
        if (lpHeight > 0) lp.height = lpHeight
        wm.updateViewLayout(view, lp)
    }

    private fun closeControlPanel() {
        controlView?.let { runCatching { wm.removeView(it) } }
        controlView = null
        controlLp = null
    }

    override fun onDestroy() {
        isRunning = false
        closeControlPanel()
        mainView?.let { runCatching { wm.removeView(it) } }
        mainView = null
        titleView = null
        frameView = null
        handler = null
        lpHolder = null
        super.onDestroy()
    }
}
