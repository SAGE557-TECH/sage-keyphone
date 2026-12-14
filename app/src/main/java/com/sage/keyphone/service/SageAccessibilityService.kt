package com.sage.keyphone.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent

/**
 * 只为「主页红键打开最近任务」而存在的无障碍服务。
 *
 * 为什么需要它：`GLOBAL_ACTION_RECENTS` 是系统级动作，普通应用没有任何 API 能拉起最近任务列表，
 * 也没有 API 能「一键清理后台」——两者都必须由一个已授权的无障碍服务代按。
 *
 * 刻意做到最小面：
 * - 不实现 onAccessibilityEvent（收到事件直接丢弃），不读窗口节点；
 * - 不申请 canRetrieveWindowContent，也不订阅文字变化事件；
 * - 只在被调用时执行一次全局动作。
 * 因此在系统设置里它看起来就是个「按一下最近任务」的开关，不会让人担心隐私。
 */
class SageAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    /** 不处理任何事件：本服务不监听界面，只在被调用时执行全局动作 */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    companion object {
        /** 服务实例；null 表示系统没绑定（未授权、被关闭或被回收） */
        @Volatile
        private var instance: SageAccessibilityService? = null

        /** 服务是否真的连着：连着才能执行全局动作 */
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

        /** 打开系统最近任务；服务没连上返回 false，由调用方给提示 */
        fun openRecents(): Boolean {
            val service = instance ?: return false
            return runCatching {
                service.performGlobalAction(GLOBAL_ACTION_RECENTS)
            }.getOrDefault(false)
        }

        /**
         * 下拉系统通知栏（v1.2.0）。
         *
         * 干掉 App 内自建的通知中心之后，待机下方向键要能直接看到系统通知；
         * 普通应用没有任何 API 能展开通知栏，只能由无障碍服务代按这一个全局动作。
         * 服务没连上返回 false，调用方据此提示去「设置-无障碍服务」开启。
         */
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
