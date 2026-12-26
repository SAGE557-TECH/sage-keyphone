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
        ShortcutKit.handleInstall(context, intent)
    }
}

object ShortcutKit {

    const val ACTION_INSTALL_SHORTCUT = "com.android.launcher.action.INSTALL_SHORTCUT"
    private const val PREFS = "sage_shortcut_meta"
    private const val KEY_IGNORED = "ignored"
    /** 上一次同步时系统里已 pinned 的 key；用于把「新出现的 pin」和「一直都在的 pin」区分开 */
    private const val KEY_SEEN_PINNED = "seen_pinned"
    const val ICON_DIR = "shortcut_icons"

    fun keyOf(packageName: String, shortcutId: String): String = "$packageName/$shortcutId"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 系统是否允许本应用（默认桌面）接收「钉快捷方式」请求。
     * false 时应用的 requestPinShortcut 会直接失败（微信那边就弹「无法添加」）。
     */
    fun canPinShortcuts(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        return runCatching { sm.isRequestPinShortcutSupported }.getOrDefault(false)
    }

    /**
     * 启动「长按图标」列出的某个应用快捷方式（微信：扫一扫/收付款/我的二维码）。
     *
     * 必须先走 LauncherApps.startShortcut(ShortcutInfo)：这类 dynamic shortcut 的目标是
     * 应用内部 Activity（未导出），普通 startActivity(parseUri) 会被拒/找不到——用户实测
     * 「快捷方式键无法打开」就是之前只走了 parseUri。startShortcut 由系统代理启动，launcher 身份可用。
     * 失败才退回 intentUri。
     */
    fun launchAppShortcut(context: Context, packageName: String, shortcutId: String, intentUri: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val la = context.getSystemService(LauncherApps::class.java)
            val info = runCatching {
                la?.getShortcuts(
                    LauncherApps.ShortcutQuery()
                        .setPackage(packageName)
                        .setShortcutIds(listOf(shortcutId))
                        .setQueryFlags(
                            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                        ),
                    Process.myUserHandle()
                )?.firstOrNull { it.id == shortcutId }
            }.getOrNull()
            if (info != null) {
                val ok = runCatching {
                    la?.startShortcut(info, null as android.graphics.Rect?, null as android.os.Bundle?)
                }.isSuccess
                if (ok) return true
            }
        }
        return launchUri(context, intentUri)
    }

    /** 本应用当前是不是「能读别人快捷方式」的默认桌面（决定 pinned 同步与长按快捷方式能不能用） */
    fun canReceiveShortcuts(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
        return runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)
    }

    /** 解析一条 INSTALL_SHORTCUT 广播并放进桌面空格（静态/动态 receiver 共用） */
    fun handleInstall(context: Context, intent: Intent): Boolean {
        if (intent.action != ACTION_INSTALL_SHORTCUT) return false
        val name = intent.getStringExtra(Intent.EXTRA_SHORTCUT_NAME) ?: return false
        @Suppress("DEPRECATION")
        val target: Intent? = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT)
        @Suppress("DEPRECATION")
        val bitmap: Bitmap? = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON)
        @Suppress("DEPRECATION")
        val iconRes: Intent.ShortcutIconResource? =
            intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
        if (target == null) return false
        return add(context, name, target, bitmap, iconRes)
    }

    /** 应用的一个「长按图标快捷方式」（微信：扫一扫 / 收付款 / 我的二维码） */
    data class AppShortcut(
        val id: String,
        val packageName: String,
        val label: String,
        val intentUri: String
    )

    /**
     * 读某个应用自己声明的快捷方式（dynamic + manifest）。
     * 这是 OPPO 等其他桌面「长按图标弹出收款码」用的就是这套：微信把扫一扫/收付款/二维码
     * 注册为 dynamic shortcut，桌面通过 LauncherApps.getShortcuts 列出来。
     * 需要本应用是默认桌面（hasShortcutHostPermission）；否则返回空表。
     */
    fun appShortcuts(context: Context, packageName: String): List<AppShortcut> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return emptyList()
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val list = runCatching {
            launcherApps.getShortcuts(
                LauncherApps.ShortcutQuery()
                    .setPackage(packageName)
                    .setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            // v1.4.1：微信「添加到桌面」的联系人是 pinned shortcut，也并进这个列表集合，
                            // 长按微信图标就能直接选，不必等系统推送信号
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                    ),
                Process.myUserHandle()
            )
        }.getOrNull() ?: return emptyList()
        return list.map { s ->
            val label = runCatching { s.shortLabel }.getOrNull()?.toString()?.takeIf { it.isNotEmpty() }
                ?: s.id
            val uri = runCatching { s.intent?.toUri(Intent.URI_INTENT_SCHEME) }.getOrNull().orEmpty()
            AppShortcut(s.id, packageName, label, uri)
        }
    }

    /**
     * 把「长按应用图标」列出的某个应用快捷方式放进桌面第一个空格（v1.3.5）。
     * 返回：1~9 = 放进的格号；0 = 这个快捷方式已经在桌面上；-1 = 9 格已满。
     * 图标用 LauncherApps.getShortcutIconDrawable 取，存成文件（与 pinned 快捷方式同一套渲染）。
     */
    fun addAppShortcut(context: Context, item: AppShortcut): Int {
        val slots = DesktopStore.load(context).toMutableList()
        val exists = slots.any {
            it?.kind == DesktopSlot.KIND_SHORTCUT &&
                it.packageName == item.packageName && it.shortcutId == item.id
        }
        if (exists) return 0
        val free = slots.indexOfFirst { it == null }
        if (free < 0) return -1
        // 用户从列表里主动选中 = 明确的添加意图：以前删过留下的墓碑要解除
        unignore(context, listOf(keyOf(item.packageName, item.id)))
        val iconFile = saveAppShortcutIcon(context, item.packageName, item.id)
        slots[free] = DesktopSlot(
            kind = DesktopSlot.KIND_SHORTCUT,
            packageName = item.packageName,
            label = item.label,
            intentUri = item.intentUri,
            shortcutId = item.id,
            iconFile = iconFile
        )
        DesktopStore.save(context, slots)
        return free + 1
    }

    private fun saveAppShortcutIcon(context: Context, packageName: String, shortcutId: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return ""
        return runCatching {
            val la = context.getSystemService(LauncherApps::class.java) ?: return ""
            val info = la.getShortcuts(
                LauncherApps.ShortcutQuery()
                    .setPackage(packageName)
                    .setShortcutIds(listOf(shortcutId))
                    .setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                    ),
                Process.myUserHandle()
            )?.firstOrNull { it.id == shortcutId } ?: return ""
            // M1：第二参是 density（dpi 值），不是像素尺寸。传 96 会被当 mdpi 取最小图 → 图标发糊；
            // 取当前屏幕 densityDpi（320/480 等）才是系统期望的清晰度
            val drawable = la.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi) ?: return ""
            val bmp = drawable.toBitmap(96, 96)
            val name = "as_" + packageName.replace('.', '_') + "_" + shortcutId.hashCode().toUInt() + ".png"
            val file = File(File(context.filesDir, ICON_DIR), name)
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            name
        }.getOrDefault("")
    }

    /** 用保存下来的 Intent URI 启动；失败 false */
    fun launchUri(context: Context, intentUri: String): Boolean {
        if (intentUri.isEmpty()) return false
        return runCatching {
            val intent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
    }

    /** 被用户在桌面删掉的快捷方式：记住不再自动补回来 */
    fun ignore(context: Context, key: String) {
        val p = prefs(context)
        val old = p.getStringSet(KEY_IGNORED, emptySet()) ?: emptySet()
        if (key in old) return
        p.edit().putStringSet(KEY_IGNORED, old + key).apply()
    }

    /**
     * v1.4.1 修：用户**再次从微信主动「添加到桌面」**同一个联系人时，清掉当初删除留下的黑名单。
     *
     * 之前删除桌面快捷方式会把它记进黑名单（防止 onResume 自动补回）；但重新添加走的是
     * ConfirmPinShortcutActivity → accept()，系统里 pinned 已在、桌面却因黑名单永远不显示，
     * 就是真机反馈的「微信联系人添加到桌面又没起效」。显式添加必须覆盖删除记忆。
     *
     * 注意：只允许「明确的添加意图」调用（确认页 accept / 系统新出现的 pin），
     * 不能在 onShortcutsChanged 里对全部 pinned 无条件解除——回调给的是该包的**完整列表**，
     * 微信更新任意一个动态快捷方式都会把所有删掉的格子一起复活。
     */
    fun unignore(context: Context, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val p = prefs(context)
        val old = p.getStringSet(KEY_IGNORED, emptySet()) ?: emptySet()
        val next = old - keys.toSet()
        if (next.size == old.size) return
        p.edit().putStringSet(KEY_IGNORED, next).apply()
    }

    /** 备份用：当前「不再补回来」的黑名单 */
    fun ignoredKeys(context: Context): List<String> =
        prefs(context).getStringSet(KEY_IGNORED, emptySet())?.toList().orEmpty()

    /** 导入用：整体替换黑名单（导入后 seen 作废，让下一轮同步重新建立基线） */
    fun replaceIgnored(context: Context, keys: Collection<String>) {
        prefs(context).edit()
            .putStringSet(KEY_IGNORED, keys.toSet())
            .remove(KEY_SEEN_PINNED)
            .apply()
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
        // B1：广播里的 Intent 是任意应用给的，带不可 URI 化的 extras 时 toUri 会抛；
        // 这里在 BroadcastReceiver 主线程，裸调会直接崩溃。改捕获，序列化失败就丢弃这条
        val intentUri = runCatching { target.toUri(Intent.URI_INTENT_SCHEME) }.getOrNull()
        if (intentUri.isNullOrEmpty()) return false
        if (slots.any { it?.kind == DesktopSlot.KIND_SHORTCUT && it.intentUri == intentUri }) return false
        val free = slots.indexOfFirst { it == null }
        if (free < 0) return false

        // v1.4.1：广播路径和 pinned 路径必须落到同一个 key 上，否则
        // ① 重加曾被删掉的联系人时解不开黑名单；② 下一轮 syncPinned 会再补一个重复格。
        val pinnedKey = pinnedKeyForIntent(context, intentUri)
        if (pinnedKey != null) unignore(context, listOf(pinnedKey))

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
            packageName = pinnedKey?.substringBefore('/') ?: pkg,
            label = name,
            intentUri = intentUri,
            shortcutId = pinnedKey?.substringAfter('/').orEmpty(),
            iconFile = iconFile
        )
        DesktopStore.save(context, slots)
        return true
    }

    /**
     * v1.4.1：系统里已 pinned、但桌面九格中还没有的快捷方式，作为「挑内容页」的**主动添加候选**。
     *
     * 之前桌面只能被动等别的应用推快捷方式（确认页 / 广播 / LauncherApps 回调），
     * 一旦 ROM 或微信版本不给通知（重加同一个联系人时尤其常见），用户就完全没有任何入口
     * 把联系人放上桌面。直接从系统 pinned 列表列出来让用户自己挑，不依赖任何推送信号。
     * 被用户删过（在黑名单里）的项也照常列出——选中即视为明确添加，会解除墓碑。
     */
    fun availablePinned(context: Context): List<DesktopSlot> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        val la = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        if (!runCatching { la.hasShortcutHostPermission() }.getOrDefault(false)) return emptyList()
        val pinned = runCatching {
            la.getShortcuts(
                LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED),
                Process.myUserHandle()
            )
        }.getOrNull() ?: return emptyList()
        val existing = DesktopStore.load(context).filterNotNull()
            .filter { it.kind == DesktopSlot.KIND_SHORTCUT }
            .mapTo(mutableSetOf()) { keyOf(it.packageName, it.shortcutId) }
        return pinned.mapNotNull { s ->
            val pkg = s.`package`.orEmpty()
            if (keyOf(pkg, s.id) in existing) return@mapNotNull null
            val label = runCatching { s.shortLabel }.getOrNull()?.toString()?.takeIf { it.isNotEmpty() }
                ?: s.id
            DesktopSlot(
                kind = DesktopSlot.KIND_SHORTCUT,
                packageName = pkg,
                label = label,
                intentUri = runCatching { s.intent?.toUri(Intent.URI_INTENT_SCHEME) }.getOrNull().orEmpty(),
                shortcutId = s.id,
                iconFile = savePinnedIcon(context, la, s)
            )
        }
    }

    /** 广播里的目标 Intent URI 若正好是系统里某条 pinned shortcut，返回其 key（best-effort） */
    private fun pinnedKeyForIntent(context: Context, intentUri: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val la = context.getSystemService(LauncherApps::class.java) ?: return null
        if (!runCatching { la.hasShortcutHostPermission() }.getOrDefault(false)) return null
        val pinned = runCatching {
            la.getShortcuts(
                LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED),
                Process.myUserHandle()
            )
        }.getOrNull() ?: return null
        return pinned.firstOrNull { s ->
            runCatching { s.intent?.toUri(Intent.URI_INTENT_SCHEME) }.getOrNull() == intentUri
        }?.let { keyOf(it.`package`.orEmpty(), it.id) }
    }

    /**
     * 默认桌面才有资格读 pinned shortcuts（`hasShortcutHostPermission`）。
     * 每次回到本应用（onHostResume）/ LauncherApps 回调调一次：新添的补进空位，用户删过的不再补。
     *
     * [forceKeys] 只由「明确的添加意图」传入（确认页 accept 成功），强制解除对应黑名单。
     * 其余情况靠 seen 集合做差量：系统里**新出现**的 pin 视为新添加并自动解除黑名单；
     * 一直都在的 pin 若被用户删过，继续跳过。这样既不复活删掉的格子，也不挡住重加。
     */
    fun syncPinned(context: Context, forceKeys: Collection<String> = emptyList()) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        if (!runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) return
        val pinned = runCatching {
            launcherApps.getShortcuts(
                LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED),
                Process.myUserHandle()
            )
        }.getOrNull() ?: return

        val p = prefs(context)
        val currentKeys = pinned.mapTo(mutableSetOf()) { keyOf(it.`package`.orEmpty(), it.id) }
        // seen 缺失 = 从旧版本升级上来的第一次同步：只建立基线，不能把现存 pinned 全当
        // 「新出现」去解除黑名单，否则老用户删掉的格子会在升级后集体复活
        val hasBaseline = p.contains(KEY_SEEN_PINNED)
        val seen = p.getStringSet(KEY_SEEN_PINNED, emptySet()) ?: emptySet()
        val fresh = if (hasBaseline) currentKeys - seen else emptySet()
        // 新出现的 pin（首次添加 / 换了个 id 重加）+ 用户明确点过「添加」的 key → 解除删除记忆
        val toUnignore = fresh + forceKeys
        unignore(context, toUnignore)
        val ignored = (p.getStringSet(KEY_IGNORED, emptySet()) ?: emptySet()) - toUnignore
        if (!hasBaseline || currentKeys != seen) {
            p.edit().putStringSet(KEY_SEEN_PINNED, currentKeys).apply()
        }
        if (pinned.isEmpty()) return

        val slots = DesktopStore.load(context).toMutableList()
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
            // M1：同上，按屏幕 densityDpi 取图，不写死 96
            val drawable = launcherApps.getShortcutIconDrawable(s, context.resources.displayMetrics.densityDpi) ?: return ""
            val bmp = drawable.toBitmap(96, 96)
            val name = "pin_" + s.`package`.orEmpty().replace('.', '_') + "_" + s.id.hashCode().toUInt() + ".png"
            val file = File(File(context.filesDir, ICON_DIR), name)
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            name
        }.getOrDefault("")
    }

    /** 启动桌面上的快捷方式格：先 LauncherApps.startShortcut（内部 Activity 也开得了），再退 intentUri */
    fun launch(context: Context, slot: DesktopSlot): Boolean {
        if (slot.shortcutId.isNotEmpty() &&
            launchAppShortcut(context, slot.packageName, slot.shortcutId, slot.intentUri)
        ) {
            return true
        }
        return launchUri(context, slot.intentUri)
    }
}
