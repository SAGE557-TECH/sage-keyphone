package com.sage.keyphone.util

import android.content.Context

/**
 * 常用应用的置顶记录（v1.3.1）。
 *
 * 「我的应用」列表一多，上下键要翻几十次才能到底。老人常用的其实就那几个，
 * 所以这里存一份**有序的包名表**，6 个封顶，顺序就是置顶顺序——位置一旦钉住就不再变，
 * 肌肉记忆不会被打乱（自动按使用频率排序会变动位置，对老人反而是干扰）。
 *
 * 几条约定：
 * - 存的是**用户自己选中过的包名**，不预置任何应用（跨机型天然兼容，天气、微信包名各机不同也无所谓）；
 * - 加载时由调用方过滤掉已卸载的包名，避免留下空位；
 * - 用 SharedPreferences 存一行换行分隔的字符串，不引入数据库。
 */
object PinnedApps {

    private const val PREFS = "sage_pinned_apps"
    private const val KEY = "packages"
    private const val SEPARATOR = "\n"

    /** 常用区最多 6 个：再多一屏放不下，也就失去了「一眼看到」的意义 */
    const val MAX = 6

    private const val SEEDED = "defaults_seeded"

    /**
     * 首次安装时预置的常用应用（4 个）。
     *
     * 这里只能用包名：应用名是各厂商可改的，包名才是稳定标识。
     * 但注册并不意味着一定装得上——所以**只播种实际已安装的那些**，
     * 装不上就跳过，宁可少一个也不要留一个点不开的空格子。
     * 覆盖四类最常用的场景：聊天（微信）、付款（支付宝）、短视频（抖音 / 快手）。
     */
    private val DEFAULT_PACKAGES = listOf(
        "com.tencent.mm",               // 微信
        "com.eg.android.AlipayGphone",  // 支付宝
        "com.ss.android.ugc.aweme",     // 抖音
        "com.smile.gifmaker"            // 快手
    )

    fun load(context: Context): List<String> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX)
    }

    /**
     * 首次运行播种默认常用应用。返回最终生效的置顶表。
     *
     * 只播一次（[SEEDED] 标记）：用户之后主动清空置顶是**他的选择**，
     * 下次启动不能再给他塞回来，否则「取消置顶」等于无效操作。
     */
    fun seedDefaults(context: Context, installed: Set<String>): List<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // 先读现有置顶（并过滤掉已卸载的）
        val current = load(context).filter { it in installed }

        if (prefs.getBoolean(SEEDED, false)) return current

        // 已经有置顶内容，但标记还是 false —— 说明这是**用户自己手动置顶的**。
        // 以前这里直接往下走去播种，结果把用户手挑的 6 个全清成了「默认 4 个」
        // （默认应用没装时甚至清成空表）。现在一律认用户的，顺手补上标记。
        if (current.isNotEmpty()) {
            prefs.edit().putBoolean(SEEDED, true).apply()
            return current
        }

        val seeded = DEFAULT_PACKAGES.filter { it in installed }.take(MAX)
        // 一个都没命中（比如还没装微信）时**不写标记**：等用户装上了，下次进来再播一次。
        // 否则先装 App 后装微信的人，永远拿不到默认置顶。
        if (seeded.isEmpty()) return emptyList()
        prefs.edit()
            .putString(KEY, seeded.joinToString(SEPARATOR))
            .putBoolean(SEEDED, true)
            .apply()
        return seeded
    }

    fun save(context: Context, packages: List<String>) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, packages.take(MAX).joinToString(SEPARATOR))
            .apply()
    }
}
