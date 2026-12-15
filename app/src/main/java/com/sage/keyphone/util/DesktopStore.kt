package com.sage.keyphone.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * 桌面格子（v1.3.4）：待机左软键从「后台」改成「桌面」后的 3×3 九格快捷方式。
 *
 * 默认九格全空，用户自己填：可以放已安装的应用，也可以放微信的扫一扫 / 付款码
 * （两个微信内部 Activity 由用户提供，见 [WeChat]）。
 *
 * 为什么不做成「微信九宫格」：用户明确说「桌面可不是只是微信」——
 * 这是一个通用桌面，微信只是其中可放的格子之一。
 */
data class DesktopSlot(
    /** [KIND_APP] / [KIND_WX_SCAN] / [KIND_WX_PAY] */
    val kind: String,
    /** 应用：包名；微信功能：空串 */
    val value: String,
    val label: String
) {
    companion object {
        const val KIND_APP = "app"
        const val KIND_WX_SCAN = "wx_scan"
        const val KIND_WX_PAY = "wx_pay"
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
                if (idx in 0 until SIZE) {
                    slots[idx] = DesktopSlot(p[1], p[2], p.drop(3).joinToString(FIELD))
                }
            }
        }
        return slots
    }

    fun save(context: Context, slots: List<DesktopSlot?>) {
        val text = slots.mapIndexedNotNull { i, s ->
            if (s == null) null else "$i$FIELD${s.kind}$FIELD${s.value}$FIELD${s.label}"
        }.joinToString(LINE)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, text)
            .apply()
    }
}

/**
 * 微信扫一扫 / 付款码的直达入口（v1.3.4）。
 *
 * 微信没有公开这两个功能的 Intent，用户给的两个内部 Activity：
 * - 扫一扫：`com.tencent.mm.plugin.scanner.ui.BaseScanUI`
 * - 付款码：`com.tencent.mm.plugin.offline.ui.WalletOfflineEntranceUI`
 *
 * 用显式 ComponentName 启动：不同微信版本这些类可能改名/改权限而失效，
 * 所以一律 runCatching，调用方拿 false 就提示「打不开，请手动打开微信」。
 * 注意：微信没安装时 startActivity 也会抛 ActivityNotFoundException。
 */
object WeChat {

    const val PACKAGE = "com.tencent.mm"
    const val ACT_SCAN = "com.tencent.mm.plugin.scanner.ui.BaseScanUI"
    const val ACT_PAY = "com.tencent.mm.plugin.offline.ui.WalletOfflineEntranceUI"
    const val ACT_HOME = "com.tencent.mm.ui.LauncherUI"

    fun open(context: Context, activity: String): Boolean = runCatching {
        context.startActivity(
            Intent()
                .setComponent(ComponentName(PACKAGE, activity))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess

    /**
     * 打开微信扫一扫。
     *
     * 用户另给的 scheme 方式更稳：`ACTION_VIEW + weixin://scanqrcode + setPackage(com.tencent.mm)`，
     * 微信版本改了内部 Activity 名也不影响。所以**先试 scheme，不行再退回显式 Activity**。
     * 用户贴的注释写「付款码界面」，但 scheme 名 scanqrcode 明显是扫一扫，按扫一扫用。
     */
    fun openScan(context: Context): Boolean {
        val byScheme = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("weixin://scanqrcode"))
                    .setPackage(PACKAGE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        if (byScheme) return true
        return open(context, ACT_SCAN)
    }

    /**
     * 兜底：扫一扫/付款码都打不开时打开微信主界面。
     * 用户确认「这两个内部入口肯定打不开」——与其干弹一句请手动打开，不如把人送进微
     * 信首页，他自己点一下就行；连首页都开不了才是真的没装微信。
     */
    fun openHome(context: Context): Boolean = open(context, ACT_HOME)
}
