package com.sage.keyphone.util

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * 桌面「快速通话」的公共约定（v1.4.1）。
 *
 * 只做一件事：在微信联系人快捷方式（微信「添加到桌面」→ 直接进入好友聊天）上，
 * 复用 wx-video-call 的后 3 步——点「+」→ 点「视频通话」→ 在弹窗里点「语音通话 / 视频通话」——
 * 把老人从「桌面一格」直接送进微信语音 / 视频通话。
 */
object WxCall {

    /** 微信包名；也是桌面操作菜单判断「这一格能不能快速通话」的依据 */
    const val WECHAT_PACKAGE = "com.tencent.mm"

    /** 通话类型：决定校准后第 3 步点弹窗左边（语音）还是右边（视频） */
    enum class Mode(val label: String) {
        VOICE("语音通话"),
        VIDEO("视频通话")
    }

    // ---- 启动信号（v1.4.1 提速）：靠「本应用切到后台」判断微信已被拉起，不再盲等 2.5 秒 ----

    /** 最近一次发起快速通话（拉起微信快捷方式）的时刻，0 表示没有进行中的发起 */
    @Volatile
    private var launchAtMs = 0L

    /** 发起后本应用 onPause 的时刻（= 微信/系统界面接管了前台）；0 表示还没观察到 */
    @Volatile
    var hostPausedAtMs: Long = 0L
        private set

    /** 拉起微信前调用：记下发起时刻并清掉上一次的切换记录 */
    fun noteLaunch() {
        launchAtMs = SystemClock.elapsedRealtime()
        hostPausedAtMs = 0L
    }

    /** MainActivity.onPause 调用：只有刚发起过快速通话（5 秒内）才把这次切后台算作信号 */
    fun noteHostPause() {
        val launch = launchAtMs
        if (launch <= 0L || hostPausedAtMs > 0L) return
        val now = SystemClock.elapsedRealtime()
        if (now - launch in 0..5_000L) hostPausedAtMs = now
    }

    /** 当前发起的时刻（无发起的返回 0）；服务用于「没等到任何信号」时的兜底计时 */
    fun launchAt(): Long = launchAtMs

    /** 一次快速通话结束（成功、失败或取消）后调用，避免下次正常切后台被误当信号 */
    fun clearLaunch() {
        launchAtMs = 0L
        hostPausedAtMs = 0L
    }

    /**
     * 打开这一次快速通话的微信聊天页（微信联系人快捷方式）。
     * 与桌面普通打开快捷方式走同一条 [ShortcutKit.launch]；失败返回 false。
     */
    fun launchShortcut(context: Context, slot: DesktopSlot): Boolean =
        ShortcutKit.launch(context, slot)
}

/**
 * 快速通话的后台设置（v1.4.1）：与 ViewModel 的 retrophone_settings 同一份 SharedPreferences。
 *
 * - [enabled]：总开关；关闭后桌面的「操作」菜单不再出现视频/语音通话
 * - [DELAY_MS] / [delayLabel]：检测到切到微信后等多久再出校准卡片 / 点击。
 *   真机微信冷启动慢时可以调大；默认 1 秒（原来固定 2.5 秒 + 1.7 秒，总 4 秒多）
 */
object WxCallSettings {
    const val PREFS = "retrophone_settings"
    const val KEY_ENABLED = "wx_call_enabled"
    const val KEY_DELAY_INDEX = "wx_call_delay_index"
    const val KEY_CALIBRATION = "sage_wx_call" // 真实校准存在 WxCallCalibration 的独立文件里

    val DELAY_MS: List<Long> = listOf(500L, 1000L, 1500L, 2500L)
    val DELAY_LABELS: List<String> = listOf("0.5 秒", "1 秒", "1.5 秒", "2.5 秒")
    const val DEFAULT_DELAY_INDEX: Int = 1

    fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun delayIndex(context: Context): Int {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_DELAY_INDEX, DEFAULT_DELAY_INDEX)
        return raw.coerceIn(0, DELAY_MS.size - 1)
    }

    fun delayMs(context: Context): Long = DELAY_MS[delayIndex(context)]

    fun delayLabel(index: Int): String = DELAY_LABELS[index.coerceIn(0, DELAY_LABELS.size - 1)]
}

/**
 * 快速通话触点校准记录（v1.4.1）。
 *
 * 为什么是坐标而不是读微信的控件树：微信的聊天页在多数机型上不向无障碍服务暴露节点，
 * wx-video-call 实测只能靠固定位置。4 个点一次校准、所有联系人通用：
 * 加号 → 视频通话入口 → 弹窗「语音通话」→ 弹窗「视频通话」。
 *
 * 坐标与「屏幕分辨率 / 密度 / 字体缩放 / 横竖屏 / 微信版本 / 导航模式」绑定：
 * 任何一项变了（换手机、改字体、微信升级）旧坐标都不可信，[load] 返回 null，
 * 下次快速通话自动重新校准，而不是照着旧坐标乱点。
 */
object WxCallCalibration {

    private const val PREFS = "sage_wx_call"
    private const val KEY = "calibration"

    enum class Step(val title: String) {
        PLUS("加号"),
        ENTRY("视频通话入口"),
        VOICE("语音通话"),
        VIDEO("视频通话")
    }

    data class Point(val x: Float, val y: Float)

    /** 当前设备的布局签名：任一维度变化都让旧校准失效 */
    fun signature(context: Context): String {
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val config = context.resources.configuration
        val wxVersion = runCatching {
            val info = context.packageManager.getPackageInfo(WxCall.WECHAT_PACKAGE, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(0L)
        val nav = runCatching {
            Settings.Secure.getString(context.contentResolver, "navigation_mode")
        }.getOrNull().orEmpty()
        return listOf(
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            config.fontScale,
            config.orientation,
            wxVersion,
            nav
        ).joinToString("|")
    }

    /**
     * 读取本机有效的校准点；没有、缺项、签名对不上或坐标越界都返回 null。
     * 调用方据此决定是先校准还是直接拨。
     */
    fun load(context: Context): Map<Step, Point>? {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
        if (raw.isEmpty()) return null
        val lines = raw.split('\n').filter { it.isNotBlank() }
        if (lines.size < Step.entries.size + 1) return null
        if (lines[0] != signature(context)) return null
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val result = HashMap<Step, Point>()
        for (line in lines.drop(1)) {
            val parts = line.split(',')
            if (parts.size != 3) continue
            val step = runCatching { Step.valueOf(parts[0]) }.getOrNull() ?: continue
            val x = parts[1].toFloatOrNull() ?: continue
            val y = parts[2].toFloatOrNull() ?: continue
            if (x < 0f || y < 0f || x > metrics.widthPixels || y > metrics.heightPixels) return null
            result[step] = Point(x, y)
        }
        return if (Step.entries.all { it in result }) result else null
    }

    fun save(context: Context, points: Map<Step, Point>) {
        val text = buildString {
            append(signature(context))
            for (step in Step.entries) {
                val p = points[step] ?: return
                append('\n').append(step.name).append(',').append(p.x).append(',').append(p.y)
            }
        }
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, text)
            .apply()
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY)
            .apply()
    }

    fun hasValid(context: Context): Boolean = load(context) != null
}
