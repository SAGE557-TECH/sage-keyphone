package com.sage.keyphone.util

import android.content.Context
import org.json.JSONObject

/**
 * 一个电视频道（v1.4.1「看电视」）。
 * [name] 是频道表里的原始名（CCTV1 / 北京卫视…），[label] 是给老人看的叫法（中央一台 / 北京卫视）。
 */
data class TvChannel(
    val name: String,
    val label: String,
    val url: String
)

/**
 * 电视频道表：照 elder-launcher 的 `assets/tv_channels.json`（60 个央视频道 / 卫视 / 成都本地台），
 * 每个频道一条直播网页地址，点开由 [com.sage.keyphone.ui.tv.TvPlayerActivity] 用全屏横屏 WebView 播放。
 *
 * 只搬频道数据和「全屏自动尝试」思路，不带它的框架、图标包与其它桌面功能，应用体积基本不变。
 */
object TvChannels {

    /** 频道名 → 老人听得懂的说法（与 elder-launcher 的叫法一致） */
    private fun naturalName(name: String): String = when (name) {
        "CCTV1" -> "中央一台"
        "CCTV2" -> "中央二台"
        "CCTV3" -> "中央三台"
        "CCTV4" -> "中央四台"
        "CCTV5" -> "中央五台"
        "CCTV5+" -> "中央五台+"
        "CCTV6" -> "中央六台"
        "CCTV7" -> "中央七台"
        "CCTV8" -> "中央八台"
        "CCTV9" -> "中央九台"
        "CCTV10" -> "中央十台"
        "CCTV11" -> "中央十一台"
        "CCTV12" -> "中央十二台"
        "CCTV13" -> "中央十三台"
        "CCTV14" -> "中央十四台"
        "CCTV15" -> "中央十五台"
        "CCTV16" -> "中央十六台"
        "CCTV17" -> "中央十七台"
        "CCTV4K" -> "中央四K"
        "CCTV风云剧场" -> "中央风云剧场"
        "CCTV第一剧场" -> "中央第一剧场"
        "CCTV怀旧剧场" -> "中央怀旧剧场"
        "CETV1" -> "中国教育一台"
        else -> name
    }

    /** 读 assets/tv_channels.json；文件缺失或格式错就返回空表（界面显示空态，不崩） */
    fun load(context: Context): List<TvChannel> = runCatching {
        val text = context.applicationContext.assets.open("tv_channels.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val array = JSONObject(text).getJSONArray("channels")
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val url = obj.optString("url").trim()
                if (name.isEmpty() || !url.startsWith("http")) continue
                add(TvChannel(name = name, label = naturalName(name), url = url))
            }
        }
    }.getOrDefault(emptyList())
}
