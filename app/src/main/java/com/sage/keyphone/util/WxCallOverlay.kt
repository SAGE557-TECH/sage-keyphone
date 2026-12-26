package com.sage.keyphone.util

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 快速通话校准用的悬浮提示层（v1.4.1）。
 *
 * 用 `TYPE_ACCESSIBILITY_OVERLAY`：无障碍服务自带悬浮窗能力，不额外申请悬浮窗权限。
 * 整层透明铺满屏幕，上方贴一张白色说明卡片；用户**直接点底下微信里的目标位置**，
 * 由本层接住这一次触摸并把屏幕坐标交回去（点卡片 / 取消按钮不会穿透成取点）。
 * 每次取完一个位置就关闭悬浮层，由服务模拟点击推进微信到下一步，再弹出下一张卡片。
 */
class WxCallOverlay(private val service: AccessibilityService) {

    private val manager = service.getSystemService(WindowManager::class.java)
    private var view: View? = null

    val showing: Boolean get() = view != null

    fun close() {
        view?.let { runCatching { manager.removeViewImmediate(it) } }
        view = null
    }

    /**
     * @param title 第几步（如「快速通话校准 1/4」）
     * @param message 要老人做的那一句话
     * @param onCancel 点「取消校准」时回调
     * @param onPick 非空时整屏取点，回调为点击处的屏幕坐标（px）
     */
    fun show(
        title: String,
        message: String,
        onCancel: () -> Unit,
        onPick: ((Float, Float) -> Unit)? = null
    ): Boolean {
        close()
        val root = object : FrameLayout(service) {
            private var touch: Pair<Float, Float>? = null

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (onPick == null) return false
                if (event.action == MotionEvent.ACTION_UP) {
                    touch = event.rawX to event.rawY
                    performClick()
                }
                if (event.action == MotionEvent.ACTION_CANCEL) touch = null
                return true
            }

            override fun performClick(): Boolean {
                super.performClick()
                val pos = touch ?: return false
                touch = null
                close()
                onPick?.invoke(pos.first, pos.second)
                return true
            }
        }

        val panel = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(245, 255, 255, 255), dp(20), dp(2), Color.argb(90, 6, 122, 70))
            setPadding(dp(18), dp(14), dp(18), dp(12))
            elevation = dp(8).toFloat()
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(14), dp(54), dp(14), 0) }
        }

        panel.addView(TextView(service).apply {
            text = title
            textSize = 19f
            setTextColor(Color.rgb(6, 122, 70))
            paint.isFakeBoldText = true
        })
        panel.addView(TextView(service).apply {
            text = message
            textSize = 16f
            setTextColor(Color.rgb(24, 28, 25))
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(0, dp(6), 0, 0)
        })
        if (onPick != null) {
            panel.addView(TextView(service).apply {
                text = "↓ 直接轻点画面里要记录的位置（不是点这里）"
                textSize = 14f
                setTextColor(Color.rgb(6, 122, 70))
                setPadding(0, dp(6), 0, 0)
            })
        }
        panel.addView(Button(service).apply {
            text = "取消校准"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.rgb(45, 52, 47))
            background = rounded(Color.rgb(238, 241, 238), dp(12))
            setOnClickListener {
                close()
                onCancel()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(44)
            ).apply { topMargin = dp(10) }
        })

        root.addView(panel)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        val added = runCatching { manager.addView(root, params) }.isSuccess
        if (!added) {
            view = null
            onCancel()
            return false
        }
        view = root
        return true
    }

    private fun rounded(color: Int, radius: Int, stroke: Int = 0, strokeColor: Int = 0) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            if (stroke > 0) setStroke(stroke, strokeColor)
        }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).toInt()
}
