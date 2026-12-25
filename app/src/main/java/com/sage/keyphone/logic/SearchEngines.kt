package com.sage.keyphone.logic

import java.net.URLEncoder

/**
 * 一个搜索引擎：名称、提交地址、关键词参数名。
 * 这张表照搬 SAGE 搜索 Lite（lite.html）里的 ENGINES，顺序与下拉框一致。
 */
data class SearchEngine(
    /** 持久化用的稳定 key（不能拿显示名当 key，名字以后可能改） */
    val key: String,
    val label: String,
    val action: String,
    val param: String
) {
    /** 拼出带关键词的搜索地址；关键词按 UTF-8 编码，空格转 %20（比 + 在各家都稳） */
    fun urlFor(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        return "$action?$param=$encoded"
    }
}

/** 默认搜索引擎：与 lite.html 下拉框第一项一致 */
const val DEFAULT_SEARCH_ENGINE: String = "baidu"

/** 搜索关键词长度上限（防止误按产生超长 URL） */
const val MAX_SEARCH_QUERY_LENGTH: Int = 80

/** SAGE 搜索 Lite 的 7 个引擎（v1.4.0 从 lite.html 重写为 Kotlin） */
val SEARCH_ENGINES: List<SearchEngine> = listOf(
    SearchEngine("baidu", "百度", "https://www.baidu.com/s", "wd"),
    SearchEngine("bing", "Bing", "https://www.bing.com/search", "q"),
    SearchEngine("sogou", "搜狗", "https://www.sogou.com/web", "query"),
    SearchEngine("so", "360 搜索", "https://www.so.com/s", "q"),
    SearchEngine("shenma", "神马搜索", "https://m.sm.cn/s", "q"),
    SearchEngine("google", "Google", "https://www.google.com/search", "q"),
    SearchEngine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/", "q")
)

fun searchEngineOf(key: String?): SearchEngine =
    SEARCH_ENGINES.firstOrNull { it.key == key } ?: SEARCH_ENGINES.first()
