package com.sage.keyphone.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.sage.keyphone.BuildConfig

/**
 * 调试后门（仅 debug 构建生效）。
 *
 * 为什么需要它：这个 App 的界面全部由触摸 + 软键驱动，一行行点下去既慢又容易被
 * 坐标误差带偏（平板密度、滚动位置都会变），验收一个界面往往要点十几次。
 * 有了它就可以直接跳：
 *
 * ```bash
 * adb shell am broadcast -a com.sage.keyphone.DEBUG_NAV --es screen FILE_MANAGER
 * adb shell am broadcast -a com.sage.keyphone.DEBUG_NAV --es screen ABOUT
 * adb shell am broadcast -a com.sage.keyphone.DEBUG_NAV --es action RESET_ONBOARDING
 * ```
 *
 * **release 里不会生效**：`BuildConfig.DEBUG` 为 false 时直接返回。
 * 之所以不做成 `src/debug/` 源集，是因为那会让 release 的清单和类结构不一致，
 * 排查线上问题时反而多一层困惑；这里用运行时开关，代价极小、边界清楚。
 */
object DebugBridge {

    private const val TAG = "SAGE-Debug"

    const val ACTION_NAV = "com.sage.keyphone.DEBUG_NAV"
    const val EXTRA_SCREEN = "screen"
    const val EXTRA_ACTION = "action"
    const val ACTION_RESET_ONBOARDING = "RESET_ONBOARDING"

    /** MainActivity 建立时挂上，退出时清掉；为空表示界面不在前台 */
    @Volatile
    var navigate: ((screen: String) -> Unit)? = null

    @Volatile
    var resetOnboarding: (() -> Unit)? = null

    fun isEnabled(): Boolean = BuildConfig.DEBUG

    fun handle(screen: String?, action: String?) {
        if (!isEnabled()) return
        Log.i(TAG, "收到调试指令 screen=$screen action=$action")
        if (action == ACTION_RESET_ONBOARDING) {
            resetOnboarding?.invoke()
            return
        }
        if (!screen.isNullOrBlank()) {
            navigate?.invoke(screen.trim().uppercase())
        }
    }
}

/** 只做转发，具体动作交给 [DebugBridge]，避免在广播里持有 ViewModel */
class DebugNavReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!DebugBridge.isEnabled()) return
        DebugBridge.handle(
            intent.getStringExtra(DebugBridge.EXTRA_SCREEN),
            intent.getStringExtra(DebugBridge.EXTRA_ACTION)
        )
    }
}
