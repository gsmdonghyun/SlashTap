package com.gsmdonghyun.slashtap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*

class ClickService : AccessibilityService() {
    companion object {
        var instance: ClickService? = null
        // 1080x2400 화면 기준 좌표 (0 = 왼쪽, 1 = 오른쪽)
        val watch = listOf(311 to 1348, 768 to 1348)
        val target = listOf(285 to 1910, 795 to 1910)
        var running = false
        val base = arrayOfNulls<IntArray>(2)
        val lit = BooleanArray(2)
        val offSince = LongArray(2)
        val nextTap = LongArray(2)
        var busyUntil = 0L
    }
    private var panel: View? = null
    private val wm get() = getSystemService(WindowManager::class.java)

    private fun params(size: Int) = WindowManager.LayoutParams(
        size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }

    override fun onServiceConnected() {
        instance = this
        val box = LinearLayout(this)
        fun button(t: String, f: (Button) -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f(this) } })
        button("자동 시작") { btn ->
            running = !running
            base.fill(null); lit.fill(false); offSince.fill(0L); nextTap.fill(0L); busyUntil = 0L
            btn.text = if (running) "정지" else "자동 시작"
        }
        wm.addView(box, params(WindowManager.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.TOP or Gravity.START })
        panel = box
    }

    // 두 곳이면 한 제스처에 담아 25ms 간격으로 누름
    fun tap(sides: List<Int>) {
        val gesture = GestureDescription.Builder()
        sides.forEachIndexed { i, side ->
            val (x, y) = target[side]
            val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            gesture.addStroke(GestureDescription.StrokeDescription(path, i * 25L, 20))
        }
        dispatchGesture(gesture.build(), null, null)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { super.onDestroy(); running = false; instance = null; panel?.let { wm.removeView(it) } }
}
