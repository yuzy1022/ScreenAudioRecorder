package com.example.screenaudiorecorder.service

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.screenaudiorecorder.R
import kotlin.math.abs

/**
 * 녹화 중 화면 위에 떠 있는 컨트롤: ● 녹화시간 | 정보 편집 | 타이머 | 일시정지/재개 | 정지 | 접기
 * - 드래그로 위치 이동
 * - 접기(‹ / ›) 또는 시간 영역 탭 → 가까운 화면 가장자리에 작은 탭으로 접힘, 탭을 누르면 다시 펼침
 * - 접힌 탭은 위아래로 드래그 가능, 반대편으로 끌어 놓으면 반대쪽 가장자리로 이동
 */
class RecordingOverlay(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStop: () -> Unit,
    private val onTimer: () -> Unit,
    private val onEdit: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val root = FrameLayout(context)

    // 펼친 상태
    private val panel = LinearLayout(context)
    private val dot = View(context)
    private val timeText = TextView(context)
    private val remainText = TextView(context)
    private val editBtn = ImageView(context)
    private val timerBtn = ImageView(context)
    private val pauseBtn = ImageView(context)
    private val stopBtn = ImageView(context)
    private val collapseBtn = ImageView(context)

    // 접힌 상태 (가장자리 탭)
    private val tab = LinearLayout(context)
    private val tabDot = View(context)
    private val tabArrow = ImageView(context)

    private var blinks = mutableListOf<ObjectAnimator>()
    private var attached = false
    private var collapsed = false
    private var countingDown = false
    /** 접힌 탭이 붙어 있는 쪽 */
    private var onRightEdge = false
    /** 접기 직전 펼친 상태의 x (같은 쪽으로 펼칠 때 복원) */
    private var expandedX = 0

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
        buildPanel()
        buildTab()
        root.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(tab, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        render()
    }

    private fun buildPanel() {
        panel.orientation = LinearLayout.HORIZONTAL
        panel.gravity = Gravity.CENTER_VERTICAL
        panel.setPadding(dp(14), dp(8), dp(4), dp(8))
        panel.background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            setColor(Color.argb(220, 20, 20, 20))
        }
        panel.elevation = dp(6).toFloat()

        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(244, 67, 54)) }
        panel.addView(dot, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(8) })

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
        panel.addView(timeCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)).apply {
            marginEnd = dp(6)
        })

        fun styleButton(v: ImageView, icon: Int, bg: Int, desc: String, size: Int = 40, pad: Int = 8, margin: Int = 4) {
            v.setImageResource(icon)
            v.setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
            v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
            v.contentDescription = desc
            panel.addView(v, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(margin) })
        }
        val gray = Color.argb(255, 66, 66, 66)
        // 버튼 순서: 일시정지 / 녹화 종료 / 타이머 / 편집
        styleButton(pauseBtn, R.drawable.ic_pause, gray, "일시정지")
        styleButton(stopBtn, R.drawable.ic_stop, Color.rgb(229, 57, 53), "정지", margin = 6)
        styleButton(timerBtn, R.drawable.ic_timer, gray, "자동 종료 타이머", margin = 6)
        styleButton(editBtn, R.drawable.ic_edit, gray, "파일명·태그 편집")
        styleButton(collapseBtn, R.drawable.ic_chevron_left, Color.TRANSPARENT, "가장자리로 접기", size = 32, pad = 4, margin = 2)

        editBtn.setOnClickListener { onEdit() }
        timerBtn.setOnClickListener { onTimer() }
        pauseBtn.setOnClickListener { onTogglePause() }
        stopBtn.setOnClickListener { onStop() }
        collapseBtn.setOnClickListener { collapse() }

        installPanelDrag(panel)
        installPanelDrag(timeCol)
    }

    private fun buildTab() {
        tab.orientation = LinearLayout.VERTICAL
        tab.gravity = Gravity.CENTER
        tab.setPadding(dp(4), dp(10), dp(4), dp(10))
        tab.alpha = 0.75f
        tab.contentDescription = "녹화 컨트롤 펼치기"
        tabDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(244, 67, 54)) }
        tab.addView(tabDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { bottomMargin = dp(4) })
        tab.addView(tabArrow, LinearLayout.LayoutParams(dp(16), dp(20)))
        installTabDrag(tab)
    }

    private fun styleTabForSide() {
        val r = dp(14).toFloat()
        tab.background = GradientDrawable().apply {
            setColor(Color.argb(200, 20, 20, 20))
            // 화면 안쪽만 둥글게
            cornerRadii = if (onRightEdge) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            else floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        }
        tabArrow.setImageResource(if (onRightEdge) R.drawable.ic_chevron_left else R.drawable.ic_chevron_right)
    }

    private fun screenWidth(): Int =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.width()
        else context.resources.displayMetrics.widthPixels

    /** 현재 펼친 패널이 화면 오른쪽 절반에 더 가까운지 */
    private fun panelOnRight(): Boolean = params.x + root.width / 2 > screenWidth() / 2

    private fun updateCollapseIcon() {
        collapseBtn.setImageResource(if (panelOnRight()) R.drawable.ic_chevron_right else R.drawable.ic_chevron_left)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installPanelDrag(view: View) {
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
                    if (moved) updateCollapseIcon() else collapse()
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installTabDrag(view: View) {
        var startY = 0; var touchY = 0f; var touchX = 0f; var moved = false
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = params.y; touchY = e.rawY; touchX = e.rawX; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - touchY; val dx = e.rawX - touchX
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved && attached) {
                        params.y = startY + dy.toInt()
                        wm.updateViewLayout(root, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        expand()
                    } else {
                        // 반대편 절반까지 끌어 놓으면 반대쪽 가장자리로
                        val right = e.rawX > screenWidth() / 2
                        if (right != onRightEdge) {
                            onRightEdge = right
                            applyCollapsedPosition()
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyCollapsedPosition() {
        styleTabForSide()
        params.gravity = Gravity.TOP or (if (onRightEdge) Gravity.END else Gravity.START)
        params.x = 0
        if (attached) wm.updateViewLayout(root, params)
    }

    fun collapse() {
        if (collapsed) return
        expandedX = params.x
        onRightEdge = panelOnRight()
        collapsed = true
        render()
        applyCollapsedPosition()
    }

    fun expand() {
        if (!collapsed) return
        collapsed = false
        render()
        params.gravity = Gravity.TOP or Gravity.START
        val sw = screenWidth()
        root.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = root.measuredWidth
        val sameSide = (expandedX + w / 2 > sw / 2) == onRightEdge
        params.x = when {
            sameSide -> expandedX
            onRightEdge -> sw - w - dp(8)
            else -> dp(8)
        }.coerceIn(0, (sw - w).coerceAtLeast(0))
        if (attached) wm.updateViewLayout(root, params)
        root.post { updateCollapseIcon() } // 레이아웃 후 실제 너비 기준
    }

    /** 현재 상태(접힘/카운트다운)에 맞게 뷰 표시 갱신 */
    private fun render() {
        panel.visibility = if (collapsed) View.GONE else View.VISIBLE
        tab.visibility = if (collapsed) View.VISIBLE else View.GONE
        val recBtns = if (countingDown) View.GONE else View.VISIBLE
        dot.visibility = recBtns
        pauseBtn.visibility = recBtns
        timerBtn.visibility = recBtns
        stopBtn.visibility = View.VISIBLE
    }

    fun show() {
        if (attached) return
        runCatching { wm.addView(root, params); attached = true }
        root.post { updateCollapseIcon() }
    }

    fun showCountdown(n: Int) {
        countingDown = true
        render()
        timeText.textSize = 22f
        timeText.text = "  $n  "
    }

    fun setRecording() {
        countingDown = false
        timeText.textSize = 16f
        render()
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
        blinks.forEach { it.cancel() }
        blinks.clear()
        val color = if (paused) Color.rgb(255, 193, 7) else Color.rgb(244, 67, 54)
        for (d in listOf(dot, tabDot)) {
            (d.background as GradientDrawable).setColor(color)
            if (paused) {
                d.alpha = 1f
            } else {
                blinks += ObjectAnimator.ofFloat(d, View.ALPHA, 1f, 0.2f).apply {
                    duration = 700
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            }
        }
    }

    fun remove() {
        blinks.forEach { it.cancel() }
        blinks.clear()
        if (attached) runCatching { wm.removeView(root) }
        attached = false
    }
}
