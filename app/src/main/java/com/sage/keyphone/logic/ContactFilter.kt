package com.sage.keyphone.logic

/**
 * 通讯录的 T9 拼音搜索。
 *
 * 系统联系人里没有拼音字段，这里用 pinyin4j（见 [Pinyin]）把姓名转成拼音，
 * 再映射成 2–9 的数字串：张三 → zhang san → 94264726，首字母 z s → 97。
 * 输入 9 或 97 或 9426 都能搜到；号码则边按数字边过滤。
 *
 * 多音字不是取第一个读音了事：行(xing/hang)、重(zhong/chong) 这类名字
 * 两种读法都进索引，否则用户按自己习惯的读法敲却搜不到人。
 * 读音组合数有上限，避免长名字把组合数炸开。
 *
 * 索引在读取联系人时算一次并存进 ContactEntry，按键过滤时只做子串判断，
 * 否则每次重组都要跑一遍转拼音，几百个联系人会明显卡顿。
 */
object ContactFilter {

    /** 一个姓名最多保留几种读音组合 */
    private const val MAX_VARIANTS: Int = 8

    /** 单个字最多取几个读音，全取会让三字名的组合数翻十倍 */
    private const val MAX_READINGS: Int = 3

    /** 索引里三段用竖线隔开，纯粹为了可读，匹配时按子串找 */
    private const val SEPARATOR = "|"

    /** 姓名转拼音，音节之间用空格分开；取不到读音的字直接跳过 */
    fun pinyinOf(name: String): String = variantsOf(name).firstOrNull().orEmpty()

    /** 把文本里的字母逐字映射成数字，非字母直接丢弃 */
    fun digitsOf(text: String): String = T9Pinyin.digitsOf(text)

    /**
     * 生成一条联系人的搜索索引：
     * 全拼的数字串 + 各音节首字母的数字串 + 原文（英文名或数字昵称也能直接搜）
     */
    fun buildIndex(name: String): String {
        val variants = variantsOf(name)
        if (variants.isEmpty()) return SEPARATOR + SEPARATOR + digitsOfNumber(name)
        val full = T9Pinyin.digitsOf(variants.joinToString("") { it.replace(" ", "") })
        val initials = T9Pinyin.digitsOf(
            variants.joinToString("") { variant ->
                variant.split(' ').mapNotNull { it.firstOrNull() }.joinToString("")
            }
        )
        return full + SEPARATOR + initials + SEPARATOR + T9Pinyin.digitsOf(name)
    }

    /** 号码只保留数字，方便边按数字边搜号 */
    fun digitsOfNumber(number: String): String = number.filter { it.isDigit() }

    /** 搜索条件为空时全部通过；姓名索引或号码任一包含条件即命中 */
    fun matches(index: String, number: String, query: String): Boolean {
        if (query.isEmpty()) return true
        if (index.contains(query)) return true
        return digitsOfNumber(number).contains(query)
    }

    /**
     * 姓名的全部读音组合，每个组合是「音节 音节」的形式。
     * 逐个字做笛卡尔积，超过上限就不再展开，保证任何名字都在毫秒级算完。
     */
    private fun variantsOf(name: String): List<String> {
        var acc = listOf("")
        for (ch in name) {
            val readings = readingsOf(ch)
            if (readings.isEmpty()) continue
            val next = ArrayList<String>(acc.size * readings.size)
            for (prefix in acc) {
                for (reading in readings) {
                    if (next.size >= MAX_VARIANTS) break
                    next.add(if (prefix.isEmpty()) reading else "$prefix $reading")
                }
            }
            if (next.isNotEmpty()) acc = next
        }
        return acc.filter { it.isNotEmpty() }
    }

    /** 汉字的读音；非汉字但属于英文字母时按原样当成一个音节 */
    private fun readingsOf(ch: Char): List<String> {
        val readings = Pinyin.readings(ch).take(MAX_READINGS)
        if (readings.isNotEmpty()) return readings
        val lower = ch.lowercaseChar()
        return if (lower in 'a'..'z') listOf(lower.toString()) else emptyList()
    }
}
