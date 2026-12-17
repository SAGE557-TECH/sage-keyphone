package com.sage.keyphone.util

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle

/**
 * 默认桌面「钉快捷方式」确认界面（v1.3.4）。
 *
 * 系统（`ShortcutManager.requestPinShortcut`）在确认前会查找默认桌面对
 * `android.content.pm.action.CONFIRM_PIN_SHORTCUT` 的 Activity——
 * **没有它 `isRequestPinShortcutSupported()` 就是 false**，应用（微信）调 requestPinShortcut
 * 会直接失败弹「无法添加」。Lawnchair 等桌面都有这一页，我们是默认桌面却缺了它。
 *
 * 收到 `LauncherApps.PinItemRequest`：弹一句确认，用户点「添加」→ `accept()` → 系统 pin 成功，
 * 随后 LauncherApps.Callback.onShortcutsChanged 会把它同步进我们的 3×3 桌面。
 * 取消时不调 accept 直接 finish（PinItemRequest 没有 reject()）。
 */
class ConfirmPinShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            finish()
            return
        }
        val request: LauncherApps.PinItemRequest? =
            intent.getParcelableExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST)
        if (request == null || !request.isValid ||
            request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT
        ) {
            finish()
            return
        }
        val label = runCatching {
            request.shortcutInfo?.shortLabel?.toString()?.takeIf { it.isNotEmpty() }
                ?: request.shortcutInfo?.id
        }.getOrNull() ?: "快捷方式"

        AlertDialog.Builder(this)
            .setTitle("添加到桌面")
            .setMessage("把「$label」放进 SAGE 桌面的空位？")
            .setPositiveButton("添加") { _, _ ->
                // M4：accept() 返回 false = 请求过期/失效，不能静默关页面——
                // 用户以为加上了，实际桌面不会出现快捷方式
                val accepted = runCatching { request.accept() }.getOrDefault(false)
                if (!accepted) {
                    android.widget.Toast.makeText(
                        this,
                        "添加失败，请重新操作",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                finish()
            }
            .setNegativeButton("取消") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
