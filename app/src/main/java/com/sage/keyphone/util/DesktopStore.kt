package com.sage.keyphone.util

import android.content.Context

/**
 * 桌面格子（v1.3.4）：待机左软键「桌面」的 3×3 九格快捷方式。
 *
 * 默认九格全空，用户自己从已安装应用里挑。**只放应用**——之前试过「微信扫一扫 / 付款码」
 * 这类跨应用深链，结果内部 Activity 与 scheme 都打不开，反而把「添加桌面」这件事搅乱了，
 * 已按用户要求整块移除，桌面先做纯应用快捷方式。
 */
data class DesktopSlot(
    /** 应用包名 */
    val packageName: String,
    val label: String
)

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
            // 旧格式是 4 段（位|kind|值|名字）；只认 kind=app，微信扫一扫/付款码那些旧格子直接丢弃
            if (p.size >= 4) {
                val idx = p[0].toIntOrNull() ?: return@forEach
                val kind = p[1]
                if (idx in 0 until SIZE && kind == "app" && p[2].isNotEmpty()) {
                    slots[idx] = DesktopSlot(p[2], p.drop(3).joinToString(FIELD))
                }
            }
        }
        return slots
    }

    fun save(context: Context, slots: List<DesktopSlot?>) {
        val text = slots.mapIndexedNotNull { i, s ->
            if (s == null) null else "$i${FIELD}app${FIELD}${s.packageName}${FIELD}${s.label}"
        }.joinToString(LINE)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, text)
            .apply()
    }
}
