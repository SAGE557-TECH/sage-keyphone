package com.sage.keyphone.util

import android.content.Context

/**
 * 桌面格子（v1.3.4）：待机左软键「桌面」的 3×3 九格。
 *
 * 两种来源（用户真实需求）：
 * - [KIND_APP]：在桌面空位里挑一个已安装应用；
 * - [KIND_SHORTCUT]：**别的应用「添加到桌面」发来的快捷方式**——微信朋友设置里的
 *   「添加到桌面」（好友聊天直达）、其他 App 的快捷方式。系统/应用把标题、图标、目标 Intent
 *   交给我们（默认桌面），这里原样存下来，点开用 Intent 直达那个聊天/功能。
 */
data class DesktopSlot(
    val kind: String = KIND_APP,
    /** 应用：应用包名；快捷方式：发起方的包名（微信 = com.tencent.mm） */
    val packageName: String,
    val label: String,
    /** 快捷方式目标 Intent 的 URI 字符串（`Intent.toUri(URI_INTENT_SCHEME)`） */
    val intentUri: String = "",
    /** 快捷方式在原应用里的 id（LauncherApps.startShortcut 兜底用） */
    val shortcutId: String = "",
    /** 快捷方式图标缓存在 filesDir 下的文件名（空 = 无图标，用首字占位） */
    val iconFile: String = ""
) {
    companion object {
        const val KIND_APP = "app"
        const val KIND_SHORTCUT = "shortcut"
    }
}

object DesktopStore {

    const val SIZE = 9

    private const val PREFS = "sage_desktop"
    private const val KEY = "slots"
    private const val LINE = "\n"
    // 用控制字符做字段分隔：应用名里可能带竖线、冒号，普通分隔符会被名字本身切断
    private const val FIELD = "\u0001"

    /** 固定返回 9 个元素，空位是 null（顺序即 0~8，对应数字键 1~9） */
    fun load(context: Context): List<DesktopSlot?> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
        val slots = MutableList<DesktopSlot?>(SIZE) { null }
        if (raw.isEmpty()) return slots
        raw.split(LINE).forEach { line ->
            val p = line.split(FIELD)
            if (p.size >= 4) {
                val idx = p[0].toIntOrNull() ?: return@forEach
                val kind = p[1]
                if (idx !in 0 until SIZE) return@forEach
                when {
                    // 应用格子（4 段）：位|app|包名|名字（名字里可能带分隔符，第 4 段起拼回）
                    kind == "app" && p[2].isNotEmpty() ->
                        slots[idx] = DesktopSlot(DesktopSlot.KIND_APP, p[2], p.drop(3).joinToString(FIELD))
                    // 快捷方式（7 段）：位|shortcut|包名|名字|intentUri|shortcutId|iconFile
                    // 旧版本的微信扫一扫/付款码（wx_scan/wx_pay）不匹配，自动丢弃
                    kind == "shortcut" && p.size >= 7 ->
                        slots[idx] = DesktopSlot(DesktopSlot.KIND_SHORTCUT, p[2], p[3], p[4], p[5], p[6])
                }
            }
        }
        return slots
    }

    fun save(context: Context, slots: List<DesktopSlot?>) {
        val text = slots.mapIndexedNotNull { i, s ->
            when {
                s == null -> null
                s.kind == DesktopSlot.KIND_SHORTCUT ->
                    "$i${FIELD}shortcut${FIELD}${s.packageName}${FIELD}${s.label}${FIELD}${s.intentUri}${FIELD}${s.shortcutId}${FIELD}${s.iconFile}"
                else -> "$i${FIELD}app${FIELD}${s.packageName}${FIELD}${s.label}"
            }
        }.joinToString(LINE)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, text)
            .apply()
    }
}
