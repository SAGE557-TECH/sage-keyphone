package com.sage.keyphone.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.sage.keyphone.util.WxCall
import com.sage.keyphone.util.WxCallCalibration
import com.sage.keyphone.util.WxCallOverlay
import com.sage.keyphone.util.WxCallSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 系统无障碍服务：两种用途，都在本机完成，不联网。
 *
 * 1. **全局动作**（v1.1.0 起）：主页红键锁屏、待机下拉通知栏、试一次最近任务。
 * 2. **微信快速通话**（v1.4.1）：只做 wx-video-call 的后 3 步——
 *    点「+」→ 点「视频通话」→ 弹窗里点「语音通话 / 视频通话」。
 *    前提是桌面那一格是微信「添加到桌面」出来的联系人快捷方式（点开已经进了聊天页）。
 *
 * 读屏范围：只订阅微信（`packageNames=com.tencent.mm`）的窗口状态事件，
 * 不枚举控件文字、不上传任何内容；点击靠 `dispatchGesture` 按校准坐标点，
 * 不需要读取窗口正文。坐标校准在首次快速通话时用悬浮提示层引导完成，一次有效，
 * 屏幕/字体/微信版本变了自动失效重校。
 */
class SageAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val overlay by lazy { WxCallOverlay(this) }
    private var callJob: Job? = null

    /** 最近一次收到微信窗口状态事件的时刻：窗口节点树为空时用它兜底判断微信在前台 */
    @Volatile
    private var lastWechatEventAt = 0L
    private var destroying = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "service connected; eventTypes=${serviceInfo?.eventTypes} flags=${serviceInfo?.flags} " +
            "pkgs=${serviceInfo?.packageNames?.joinToString()}")
    }

    /** 只收微信的窗口切换事件（配置里已限定包名）；别的什么都不看 */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() == WxCall.WECHAT_PACKAGE) {
            lastWechatEventAt = SystemClock.elapsedRealtime()
            Log.d(TAG, "wx event type=${event.eventType} cls=${event.className}")
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        cancelCall()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        destroying = true
        cancelCall()
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    private fun cancelCall() {
        callJob?.cancel()
        callJob = null
        overlay.close()
    }

    // ---------------------------------------------------------------- 快速通话

    /**
     * 开始一次快速通话（由 [com.sage.keyphone.logic.PhoneViewModel] 在打开微信联系人快捷方式后调用）。
     * 已校准 → 直接按 3 个坐标点；没校准 / 签名过期 → 先引导校准 4 个位置再拨。
     *
     * @return false 表示上一次还没结束，调用方应提示稍后
     */
    fun startWxCall(mode: WxCall.Mode): Boolean {
        if (callJob?.isActive == true) {
            toast("正在执行上一次快速通话，请稍候")
            return false
        }
        // 清掉旧时间：只认这次发起之后微信发来的窗口事件
        lastWechatEventAt = 0L
        Log.d(TAG, "startWxCall mode=${mode.name} calibrated=${WxCallCalibration.hasValid(this)}")
        callJob = scope.launch { runWxCall(mode) }
        return true
    }

    private suspend fun runWxCall(mode: WxCall.Mode) {
        try {
            if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
                throw WxAbort("请先解锁屏幕")
            }
            val saved = WxCallCalibration.load(this)
            val delayMs = WxCallSettings.delayMs(this)
            Log.d(TAG, "run start mode=${mode.name} saved=${saved != null} delayMs=$delayMs")
            // 启动信号（v1.4.1 提速）：优先看「本应用切到后台」（MainActivity onPause 上报，说明
            // 微信已被拉起），其次看微信窗口是否在前台；最多等 1.8 秒找信号。
            // 部分 ROM / 微信版本不暴露根节点也不给事件 → 找不到信号时按发起时刻兜底计时。
            // 找到信号后再只等设置里的档位（默认 1 秒，原来是固定 2.5 秒 + 1.7 秒）。
            val launchAt = WxCall.launchAt().takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            var baseAt = 0L
            val deadline = SystemClock.elapsedRealtime() + 1800L
            while (SystemClock.elapsedRealtime() < deadline) {
                val paused = WxCall.hostPausedAtMs
                if (paused > 0L) {
                    baseAt = paused
                    break
                }
                if (isWechatForeground()) {
                    baseAt = SystemClock.elapsedRealtime()
                    break
                }
                delay(40L)
            }
            logForeground("startSignal baseAt=$baseAt delayMs=$delayMs launchAge=${SystemClock.elapsedRealtime() - launchAt}")
            val remain = if (baseAt > 0L) {
                baseAt + delayMs - SystemClock.elapsedRealtime()
            } else {
                launchAt + delayMs - SystemClock.elapsedRealtime()
            }
            if (remain > 0L) delay(remain)
            if (saved == null) calibrateAndDial(mode) else dialWithSavedPoints(mode, saved)
        } catch (e: CancellationException) {
            overlay.close()
            Log.d(TAG, "cancelled")
            if (!destroying) toast("已取消快速通话")
            throw e
        } catch (e: WxAbort) {
            overlay.close()
            Log.d(TAG, "abort: ${e.message}")
            toast(e.message ?: "快速通话失败", long = true)
        } catch (e: Exception) {
            overlay.close()
            Log.d(TAG, "error", e)
            toast("快速通话失败：${e.message ?: "未知错误"}", long = true)
        } finally {
            overlay.close()
            WxCall.clearLaunch()
        }
    }

    /** 已校准：点「+」→ 等面板 → 点「视频通话」入口 → 等弹窗 → 点对应通话 */
    private suspend fun dialWithSavedPoints(mode: WxCall.Mode, points: Map<WxCallCalibration.Step, WxCallCalibration.Point>) {
        val plus = points[WxCallCalibration.Step.PLUS] ?: throw WxAbort("校准数据不完整，请重新校准")
        val entry = points[WxCallCalibration.Step.ENTRY] ?: throw WxAbort("校准数据不完整，请重新校准")
        val confirmStep = if (mode == WxCall.Mode.VIDEO) WxCallCalibration.Step.VIDEO else WxCallCalibration.Step.VOICE
        val confirm = points[confirmStep] ?: throw WxAbort("校准数据不完整，请重新校准")

        Log.d(TAG, "dial saved mode=${mode.name} plus=$plus entry=$entry confirm=$confirm")
        tap(plus)
        delay(950L)
        logForeground("after +")
        tap(entry)
        delay(900L)
        logForeground("after entry")
        tap(confirm)
        delay(450L)
        toast("已发出${mode.label}，等待微信接通")
    }

    /**
     * 首次 / 失效后：引导轻点 4 个位置。
     * 前两步（加号、视频通话入口）取完点后立刻真点一下，把微信推进到下一层界面再取下一个位置；
     * 后两步（语音/视频按钮）只记录坐标、不点，避免校准过程中直接把电话拨出去。
     * 四个点存好后，弹窗还停在原地——直接点目标模式那一下，校准和首次拨号一次完成。
     */
    private suspend fun calibrateAndDial(mode: WxCall.Mode) {
        toast("首次使用快速通话：按屏幕提示轻点 4 个位置，只需校准一次", long = true)
        val points = HashMap<WxCallCalibration.Step, WxCallCalibration.Point>()

        val plus = pickPoint(
            "快速通话校准 1/4",
            "请轻点聊天输入栏右侧的「＋」按钮\n（点中后会自动打开功能面板）"
        )
        points[WxCallCalibration.Step.PLUS] = plus
        tap(plus)
        delay(1100L)
        logForeground("after +")

        val entry = pickPoint(
            "快速通话校准 2/4",
            "请轻点面板里的「视频通话」按钮\n（有的微信写「音视频通话」）\n（点中后会自动弹出语音/视频选择）"
        )
        points[WxCallCalibration.Step.ENTRY] = entry
        tap(entry)
        delay(1000L)
        logForeground("after entry")

        val voice = pickPoint(
            "快速通话校准 3/4",
            "请轻点弹窗里的「语音通话」位置\n（只记录位置，不会拨出）"
        )
        points[WxCallCalibration.Step.VOICE] = voice
        delay(180L)

        val video = pickPoint(
            "快速通话校准 4/4",
            "请轻点弹窗里的「视频通话」位置\n（只记录位置，不会拨出）"
        )
        points[WxCallCalibration.Step.VIDEO] = video

        WxCallCalibration.save(this, points)
        toast("4 个位置已保存，马上拨出${mode.label}")
        delay(300L)
        val target = points.getValue(
            if (mode == WxCall.Mode.VIDEO) WxCallCalibration.Step.VIDEO else WxCallCalibration.Step.VOICE
        )
        tap(target)
        delay(500L)
        toast("已发出${mode.label}，等待微信接通")
    }

    /** 弹一张取点卡片，等用户点屏幕上的目标位置；取消则取消整个快速通话任务 */
    private suspend fun pickPoint(title: String, message: String): WxCallCalibration.Point {
        val point = suspendCancellableCoroutine { cont ->
            val shown = overlay.show(
                title = title,
                message = message,
                onCancel = { callJob?.cancel() },
                onPick = { x, y ->
                    Log.d(TAG, "pick $title -> ($x, $y)")
                    if (cont.isActive) cont.resume(WxCallCalibration.Point(x, y))
                }
            )
            Log.d(TAG, "overlay show '$title' -> $shown")
            if (!shown) callJob?.cancel()
            cont.invokeOnCancellation { overlay.close() }
        }
        val (w, h) = screenSize()
        if (point.x < 0f || point.y < 0f || point.x > w || point.y > h) {
            throw WxAbort("取点超出屏幕，请重试")
        }
        return point
    }

    private suspend fun tap(point: WxCallCalibration.Point) {
        val path = Path().apply { moveTo(point.x, point.y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
            .build()
        val accepted = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Log.d(TAG, "tap completed (${point.x}, ${point.y})")
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.d(TAG, "tap cancelled (${point.x}, ${point.y})")
                }
            }, handler)
        }.getOrDefault(false)
        Log.d(TAG, "tap (${point.x}, ${point.y}) accepted=$accepted")
        if (!accepted) {
            throw WxAbort("系统拒绝模拟点击：请到系统设置把辅助服务关闭再打开一次")
        }
        // 不等待回调：回调只写日志；固定给手势留执行时间
        delay(120L)
    }

    /** 诊断日志：只记录当前前台是谁，不再因为判定失败而中止流程（真机上微信节点树常为空） */
    private fun logForeground(note: String) {
        val rootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        val age = if (lastWechatEventAt > 0L) SystemClock.elapsedRealtime() - lastWechatEventAt else -1L
        Log.d(TAG, "$note rootPkg=$rootPkg lastWxEventAge=$age")
    }

    /**
     * 微信是否在前台：优先看当前活动窗口的包名；部分微信版本会隐藏节点树导致拿不到，
     * 此时退回「本次发起之后是否收到过微信的窗口切换事件」。
     */
    private fun isWechatForeground(): Boolean {
        val pkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!pkg.isNullOrEmpty()) return pkg == WxCall.WECHAT_PACKAGE
        val now = SystemClock.elapsedRealtime()
        return lastWechatEventAt > 0L && now - lastWechatEventAt <= 10_000L
    }

    private fun screenSize(): Pair<Int, Int> {
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(android.view.WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun toast(message: String, long: Boolean = false) {
        runCatching {
            Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    private class WxAbort(message: String) : Exception(message)

    companion object {
        private const val TAG = "SageCall"

        /** 服务实例；null 表示系统没绑定（未授权、被关闭或被回收） */
        @Volatile
        private var instance: SageAccessibilityService? = null

        /** 服务是否真的连着：连着才能执行全局动作 / 快速通话 */
        fun isConnected(): Boolean = instance != null

        /**
         * 用户在系统设置里是否勾选了本服务。
         * 读的是 Settings.Secure 的授权名单，不需要任何权限；
         * 与 [isConnected] 分开是因为「勾了但还没绑上」要给出不同的话。
         */
        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, SageAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            if (enabled.isEmpty()) return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            for (entry in splitter) {
                if (TextUtils.equals(entry, expected.flattenToString()) ||
                    TextUtils.equals(entry, expected.flattenToShortString())
                ) {
                    return true
                }
            }
            return false
        }

        /** 桌面「操作 → 语音/视频通话」入口：服务没连上返回 false，由 ViewModel 给提示 */
        fun startWxCall(mode: WxCall.Mode): Boolean = instance?.startWxCall(mode) ?: false

        /** 打开系统最近任务；服务没连上返回 false，由调用方给提示 */
        fun openRecents(): Boolean {
            val service = instance ?: return false
            return runCatching {
                service.performGlobalAction(GLOBAL_ACTION_RECENTS)
            }.getOrDefault(false)
        }

        /**
         * 锁屏（v1.3.0 起主页红键的动作）。
         *
         * 普通应用锁屏要 DEVICE_ADMIN 且会被用户视为高危权限，
         * 无障碍的 `GLOBAL_ACTION_LOCK_SCREEN`（API 28+）是唯一不需要申请设备管理员的途径。
         * 低版本或服务没连上时返回 false，由调用方提示。
         */
        fun lockScreen(): Boolean {
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) return false
            val service = instance ?: return false
            return runCatching {
                service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }.getOrDefault(false)
        }

        fun pullDownNotifications(): Boolean {
            val service = instance ?: return false
            return runCatching {
                service.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            }.getOrDefault(false)
        }
    }
}
