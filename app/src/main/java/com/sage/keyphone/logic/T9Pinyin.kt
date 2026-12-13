package com.sage.keyphone.logic

/**
 * T9 数字键盘与拼音字母之间的换算。
 *
 * 老式键盘机的拼音输入法不需要逐个敲字母：一个数字键代表三到四个字母，
 * 所以敲 6 4 就是 "ni"，敲 9 4 2 6 4 就是 "zhong"。
 * 这里只负责「拼音串 ↔ 数字串」这一件事，候选字由 PinyinDictionary 提供。
 */
object T9Pinyin {

    /** 标准 T9 映射，必须与键盘上键帽的 ABC/DEF 标注完全一致 */
    private val LETTER_TO_DIGIT: Map<Char, Char> = buildMap {
        "abc".forEach { put(it, '2') }
        "def".forEach { put(it, '3') }
        "ghi".forEach { put(it, '4') }
        "jkl".forEach { put(it, '5') }
        "mno".forEach { put(it, '6') }
        "pqrs".forEach { put(it, '7') }
        "tuv".forEach { put(it, '8') }
        "wxyz".forEach { put(it, '9') }
    }

    /** 数字键最多能拼出的拼音长度，超过就不再接受，避免缓冲区无限长 */
    const val MAX_DIGITS: Int = 6

    /** 一屏显示几个候选字，正好占满一行且不至于挤成一条线 */
    const val PAGE_SIZE: Int = 6

    /** 候选字总数上限，够翻七页，再多用户也不会翻 */
    const val MAX_CANDIDATES: Int = 42

    /** 把字母映射成数字，非字母直接丢弃（ü 已在 pinyin4j 里转成 v） */
    fun digitsOf(text: String): String = buildString(text.length) {
        for (ch in text) LETTER_TO_DIGIT[ch.lowercaseChar()]?.let { append(it) }
    }
}
