package com.example.screenaudiorecorder.service

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.screenaudiorecorder.R
import kotlin.math.abs

/**
 * 녹화 중 화면 위에 떠 있는 컨트롤: ● 녹화시간 | 일시정지/재개 | 정지
 * - 드래그로 위치 이동, 시간 영역을 탭하면 버튼을 접고 펼침
 */
class RecordingOverlay(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStop: () -> Unit,
    private val onTimer: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val root = LinearLayout(context)
    private val dot = View(context)
    private val timeText = TextView(context)
    private val remainText = TextView(context)
    private val timerBtn = ImageView(context)
    private val pauseBtn = ImageView(context)
    private val stopBtn = ImageView(context)
    private var blink: ObjectAnimator? = null
    private var attached = false
    private var collapsed = false

    private val params = WindowManager.LayoutParams(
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

    init {
        root.orientation = LinearLayout.HORIZONTAL
        root.gravity = Gravity.CENTER_VERTICAL
        root.setPadding(dp(14), dp(8), dp(8), dp(8))
        root.background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            setColor(Color.argb(220, 20, 20, 20))
        }
        root.elevation = dp(6).toFloat()

        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(244, 67, 54)) }
        root.addView(dot, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(8) })

        timeText.setTextColor(Color.WHITE)
        timeText.textSize = 16f
        timeText.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        timeText.text = "00:00"
        // 녹화 시간 + (자동 종료 설정 시) 남은 시간
        val timeCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        timeCol.addView(timeText)
        remainText.setTextColor(Color.rgb(255, 213, 79))
        remainText.textSize = 11f
        remainText.typeface = Typeface.MONOSPACE
        remainText.visibility = View.GONE
        timeCol.addView(remainText)
        root.addView(timeCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)).apply {
            marginEnd = dp(6)
        })
        timeCol.setOnClickListener(null)

        fun styleButton(v: ImageView, icon: Int, bg: Int) {
            v.setImageResource(icon)
            v.setPadding(dp(8), dp(8), dp(8), dp(8))
            v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
        }
        styleButton(pauseBtn, R.drawable.ic_pause, Color.argb(255, 66, 66, 66))
        styleButton(stopBtn, R.drawable.ic_stop, Color.rgb(229, 57, 53))
        styleButton(timerBtn, R.drawable.ic_timer, Color.argb(255, 66, 66, 66))
        root.addView(timerBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) })
        timerBtn.setOnClickListener { onTimer() }
        timerBtn.contentDescription = "자동 종료 타이머"
        root.addView(pauseBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) })
        root.addView(stopBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(6) })
        pauseBtn.setOnClickListener { onTogglePause() }
        stopBtn.setOnClickListener { onStop() }
        pauseBtn.contentDescription = "일시정지"
        stopBtn.contentDescription = "정지"

        installDrag(root)
        installDrag(timeCol)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installDrag(view: View) {
        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f; var moved = false
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y; touchX = e.rawX; touchY = e.rawY; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX; val dy = e.rawY - touchY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved && attached) {
                        params.x = startX + dx.toInt(); params.y = startY + dy.toInt()
                        wm.updateViewLayout(root, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) toggleCollapsed()
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleCollapsed() {
        collapsed = !collapsed
        val vis = if (collapsed) View.GONE else View.VISIBLE
        pauseBtn.visibility = vis
        stopBtn.visibility = vis
        timerBtn.visibility = vis
    }

    fun show() {
        if (attached) return
        runCatching { wm.addView(root, params); attached = true }
    }

    fun showCountdown(n: Int) {
        pauseBtn.visibility = View.GONE
        timerBtn.visibility = View.GONE
        stopBtn.visibility = View.VISIBLE
        dot.visibility = View.GONE
        timeText.textSize = 22f
        timeText.text = "  $n  "
    }

    fun setRecording() {
        dot.visibility = View.VISIBLE
        timeText.textSize = 16f
        if (!collapsed) { pauseBtn.visibility = View.VISIBLE; stopBtn.visibility = View.VISIBLE; timerBtn.visibility = View.VISIBLE }
        setPaused(false)
    }

    fun setTime(text: String) {
        timeText.text = text
    }

    /** 자동 종료까지 남은 시간 (null 이면 숨김) */
    fun setRemaining(text: String?) {
        if (text == null) {
            remainText.visibility = View.GONE
        } else {
            remainText.visibility = View.VISIBLE
            remainText.text = "⏱ $text"
        }
    }

    fun setPaused(paused: Boolean) {
        pauseBtn.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        pauseBtn.contentDescription = if (paused) "재개" else "일시정지"
        blink?.cancel()
        if (paused) {
            dot.alpha = 1f
            (dot.background as GradientDrawable).setColor(Color.rgb(255, 193, 7))
        } else {
            (dot.background as GradientDrawable).setColor(Color.rgb(244, 67, 54))
            blink = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.2f).apply {
                duration = 700
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
    }

    fun remove() {
        blink?.cancel()
        if (attached) runCatching { wm.removeView(root) }
        attached = false
    }
}
