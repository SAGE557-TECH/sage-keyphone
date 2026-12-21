package com.sage.keyphone.util

import android.content.Context

/**
 * 常用联系人：1~9 九个快捷键（v1.3.2）。
 *
 * 老人打电话的真实路径是「找到儿子的号码 → 拨出」，不关心号码本身。
 * 所以把 1~9 直接绑到人身上：待机界面按一下数字就知道是谁，再按绿键拨出——
 * 不用长按（老式快捷拨号要长按，老人经常按不够久），也不用先进通讯录翻。
 *
 * 几条约定：
 * - **按一位数字即触发**，不显示候选列表（用户明确要求「点一下就知道」）；
 * - 号码**存快照**而不是联系人 ID：号码改了以后这里还是旧号，但删了联系人不会变成空引用；
 *   对老人来说「打不通」比「联系人不见了」更好解释，用户也可以在设置里重新绑；
 * - 存 SharedPreferences，格式 `位|姓名|号码`，一行一个。
 */
data class QuickContact(
    /** 1~9 */
    val slot: Int,
    val name: String,
    val number: String
)

object QuickContacts {

    const val SLOTS = 9

    private const val PREFS = "sage_quick_contacts"
    private const val KEY = "entries"
    private const val SEP_LINE = "\n"
    private const val SEP_FIELD = "|"

    fun load(context: Context): List<QuickContact> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(SEP_LINE).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size < 3) return@mapNotNull null
            val slot = parts[0].toIntOrNull() ?: return@mapNotNull null
            if (slot !in 1..SLOTS) return@mapNotNull null
            val name = parts[1]
            val number = parts[2]
            if (number.isEmpty()) null else QuickContact(slot, name, number)
        }.sortedBy { it.slot }
    }

    private fun save(context: Context, list: List<QuickContact>) {
        val text = list.filter { it.number.isNotEmpty() }
            .sortedBy { it.slot }
            .joinToString(SEP_LINE) { "${it.slot}${SEP_FIELD}${it.name}${SEP_FIELD}${it.number}" }
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, text)
            .apply()
    }

    /** 把某个联系人绑到 [slot]，覆盖原来那个。返回最新的整表 */
    fun bind(context: Context, slot: Int, name: String, number: String): List<QuickContact> {
        val next = load(context).filter { it.slot != slot } + QuickContact(slot, name, number)
        save(context, next)
        return next.sortedBy { it.slot }
    }

    /** 用备份内容整体替换（v1.3.8 导入）：同一位只留一个，槽位不合法的丢弃 */
    fun replaceAll(context: Context, list: List<QuickContact>): List<QuickContact> {
        val cleaned = list
            .filter { it.slot in 1..SLOTS && it.number.isNotEmpty() }
            .distinctBy { it.slot }
            .sortedBy { it.slot }
        save(context, cleaned)
        return cleaned
    }

    fun clear(context: Context, slot: Int): List<QuickContact> {
        val next = load(context).filter { it.slot != slot }
        save(context, next)
        return next
    }

    fun find(context: Context, slot: Int): QuickContact? =
        load(context).firstOrNull { it.slot == slot }
}
