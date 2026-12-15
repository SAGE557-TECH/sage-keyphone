package com.sage.keyphone.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 应用「添加到桌面」的快捷方式接收（v1.3.4 真正需求）。
 *
 * 用户在微信「朋友设置 → 添加到桌面」点一下后，微信会把「好友聊天直达」这类快捷方式
 * 交给当前默认桌面（本应用已设默认桌面）。接收有两条路：
 *
 * 1. **Android 8+ 的 pinned shortcut**：App 调 `ShortcutManager.requestPinShortcut`，
 *    系统登记为 pinned，默认桌面通过 `LauncherApps.getShortcuts(FLAG_MATCH_PINNED)` 读出来。
 *    vivo/OriginOS 16 上的微信「添加到桌面」走的多半是这条。
 * 2. **老式 `INSTALL_SHORTCUT` 广播**：`com.android.launcher.action.INSTALL_SHORTCUT`，
 *    带名字/图标/目标 Intent。国产 App（阿里系等）仍用，双保险。
 *
 * 收到后统一存成 [DesktopSlot.KIND_SHORTCUT]：标题 + 目标 Intent（URI 串）+ 图标文件，
 * 放进 3×3 第一个空位。点开时按 Intent 直达。
 */
class ShortcutInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ShortcutKit.ACTION_INSTALL_SHORTCUT) return
        val name = intent.getStringExtra(Intent.EXTRA_SHORTCUT_NAME) ?: return
        @Suppress("DEPRECATION")
        val target: Intent? = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT)
        @Suppress("DEPRECATION")
        val bitmap: Bitmap? = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON)
        @Suppress("DEPRECATION")
        val iconRes: Intent.ShortcutIconResource? =
            intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
        if (target == null) return
        ShortcutKit.add(context, name, target, bitmap, iconRes)
    }
}

object ShortcutKit {

    const val ACTION_INSTALL_SHORTCUT = "com.android.launcher.action.INSTALL_SHORTCUT"
    private const val PREFS = "sage_shortcut_meta"
    private const val KEY_IGNORED = "ignored"
    const val ICON_DIR = "shortcut_icons"

    fun keyOf(packageName: String, shortcutId: String): String = "$packageName/$shortcutId"

    /** 被用户在桌面删掉的 pinned 快捷方式：记住不再自动补回来 */
    fun ignore(context: Context, key: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getStringSet(KEY_IGNORED, emptySet()) ?: emptySet()
        if (key in old) return
        prefs.edit().putStringSet(KEY_IGNORED, old + key).apply()
    }

    /**
     * 收到一个「添加到桌面」请求：标题 + 目标 Intent + 可选图标。
     * 放进第一个空位；重复（同目标 Intent）或 9 格满了就忽略。返回是否放入。
     */
    fun add(
        context: Context,
        name: String,
        target: Intent,
        bitmap: Bitmap?,
        iconRes: Intent.ShortcutIconResource?
    ): Boolean {
        val slots = DesktopStore.load(context).toMutableList()
        val intentUri = target.toUri(Intent.URI_INTENT_SCHEME)
        if (slots.any { it?.kind == DesktopSlot.KIND_SHORTCUT && it.intentUri == intentUri }) return false
        val free = slots.indexOfFirst { it == null }
        if (free < 0) return false

        val pkg = target.component?.packageName ?: target.`package` ?: ""
        var iconFile = ""
        var bmp = bitmap
        if (bmp == null && iconRes != null) {
            bmp = runCatching {
                val res = context.packageManager.getResourcesForApplication(iconRes.packageName)
                val id = res.getIdentifier(iconRes.resourceName, null, null)
                if (id == 0) null else res.getDrawable(id, null).toBitmap(96, 96)
            }.getOrNull()
        }
        if (bmp != null && bmp.width > 0) {
            iconFile = "sc_" + UUID.randomUUID().toString().take(8) + ".png"
            runCatching {
                val file = File(File(context.filesDir, ICON_DIR), iconFile)
                file.parentFile?.mkdirs()
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }.onFailure { iconFile = "" }
        }

        slots[free] = DesktopSlot(
            kind = DesktopSlot.KIND_SHORTCUT,
            packageName = pkg,
            label = name,
            intentUri = intentUri,
            shortcutId = "",
            iconFile = iconFile
        )
        DesktopStore.save(context, slots)
        return true
    }

    /**
     * 默认桌面才有资格读 pinned shortcuts（`hasShortcutHostPermission`）。
     * 每次回到本应用（onHostResume）调一次：新添的补进空位，用户删过的不再补。
     */
    fun syncPinned(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        if (!runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) return
        val pinned = runCatching {
            launcherApps.getShortcuts(
                LauncherApps.ShortcutQuery().setQueryFlags(ShortcutManager.FLAG_MATCH_PINNED),
                Process.myUserHandle()
            )
        }.getOrNull() ?: return
        if (pinned.isEmpty()) return

        val slots = DesktopStore.load(context).toMutableList()
        val ignored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_IGNORED, emptySet()) ?: emptySet()
        val existing = slots.filterNotNull()
            .filter { it.kind == DesktopSlot.KIND_SHORTCUT }
            .mapTo(mutableSetOf()) { keyOf(it.packageName, it.shortcutId) }

        var changed = false
        var free = slots.indexOfFirst { it == null }
        for (s in pinned) {
            // ShortcutInfo 的取包名方法是 getPackage()（没有 getPackageName），短标签 getShortLabel()
            val pkg = s.`package`.orEmpty()
            val key = keyOf(pkg, s.id)
            if (key in existing || key in ignored) continue
            if (free < 0) break
            val label = runCatching { s.shortLabel }.getOrNull()?.toString()?.takeIf { it.isNotEmpty() }
                ?: s.id
            val iconFile = savePinnedIcon(context, launcherApps, s)
            val uri = runCatching { s.intent?.toUri(Intent.URI_INTENT_SCHEME) }.getOrNull().orEmpty()
            slots[free] = DesktopSlot(
                kind = DesktopSlot.KIND_SHORTCUT,
                packageName = pkg,
                label = label,
                intentUri = uri,
                shortcutId = s.id,
                iconFile = iconFile
            )
            existing += key
            changed = true
            free = slots.indexOfFirst { it == null }
        }
        if (changed) DesktopStore.save(context, slots)
    }

    private fun savePinnedIcon(context: Context, launcherApps: LauncherApps, s: ShortcutInfo): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return ""
        return runCatching {
            val drawable = launcherApps.getShortcutIconDrawable(s, 96) ?: return ""
            val bmp = drawable.toBitmap(96, 96)
            val name = "pin_" + s.`package`.orEmpty().replace('.', '_') + "_" + s.id.hashCode().toUInt() + ".png"
            val file = File(File(context.filesDir, ICON_DIR), name)
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            name
        }.getOrDefault("")
    }

    /** 按保存的 Intent 启动快捷方式；失败返回 false */
    fun launch(context: Context, slot: DesktopSlot): Boolean {
        if (slot.intentUri.isNotEmpty()) {
            val opened = runCatching {
                val intent = Intent.parseUri(slot.intentUri, Intent.URI_INTENT_SCHEME)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }.isSuccess
            if (opened) return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && slot.shortcutId.isNotEmpty()) {
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            // 用 ShortcutInfo 这版 startShortcut（String+id 的 5 参数重载是更高版本才有）
            val info = runCatching {
                launcherApps.getShortcuts(
                    LauncherApps.ShortcutQuery()
                        .setPackage(slot.packageName)
                        .setQueryFlags(ShortcutManager.FLAG_MATCH_PINNED),
                    Process.myUserHandle()
                )?.firstOrNull { it.id == slot.shortcutId }
            }.getOrNull() ?: return false
            return runCatching {
                launcherApps.startShortcut(
                    info,
                    null as android.graphics.Rect?,
                    null as android.os.Bundle?
                )
            }.isSuccess
        }
        return false
    }
}
