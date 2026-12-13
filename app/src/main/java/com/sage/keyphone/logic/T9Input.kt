package com.sage.keyphone.logic

/**
 * T9 多击输入状态机。
 *
 * 纯 Kotlin，不依赖 Compose 与 Android：
 * 同一按键在 600ms 内连按，循环切换该键上的字母并替换刚输入的那个字符；
 * 超过 600ms 或换了按键，则另起一个新字符。「#」的符号与字母同一套规则。
 *
 * 星号不在这里处理大小写：切模式属于界面状态，由 ViewModel 维护，
 * 但每次切模式都要 reset()，否则「2 星号 2」会被当成同一组而替换掉前一个字。
 */
class T9Input(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    private var lastKey: Char? = null
    private var lastPressAt: Long = 0L
    private var cycleIndex: Int = 0

    /** 返回按键后的新正文；键位没有字符映射时原样返回 */
    fun press(key: Char, text: String, upperCase: Boolean): String = when (key) {
        in '2'..'9' -> pressSequence(key, text, LETTERS.getValue(key), upperCase)
        '0' -> {
            reset()
            text + SPACE
        }
        '#' -> pressSequence(key, text, SYMBOLS, false)
        else -> {
            reset()
            text
        }
    }

    /** 发送完成、清空内容、切界面时调用，避免把旧的分组带到下一次输入 */
    fun reset() {
        lastKey = null
        lastPressAt = 0L
        cycleIndex = 0
    }

    private fun pressSequence(
        key: Char,
        text: String,
        sequence: String,
        upperCase: Boolean
    ): String {
        val stamp = now()
        // 只有「同一个键 + 未超时 + 有内容」才视为继续同一组，替换最后一个字符
        val continuing = lastKey == key && stamp - lastPressAt <= timeoutMs && text.isNotEmpty()
        val index = if (continuing) (cycleIndex + 1) % sequence.length else 0
        lastKey = key
        lastPressAt = stamp
        cycleIndex = index
        val raw = sequence[index]
        val typed = if (upperCase) raw.uppercaseChar() else raw
        return if (continuing) text.dropLast(1) + typed else text + typed
    }

    companion object {
        /** 多击分组超时 */
        const val DEFAULT_TIMEOUT_MS: Long = 600L

        /** 数字键 1 没有字母，保持空映射 */
        private val LETTERS: Map<Char, String> = mapOf(
            '2' to "abc",
            '3' to "def",
            '4' to "ghi",
            '5' to "jkl",
            '6' to "mno",
            '7' to "pqrs",
            '8' to "tuv",
            '9' to "wxyz"
        )

        /** 井号键循环的常用符号 */
        private val SYMBOLS: String = listOf(
            ".", ",", "?", "!", ":", ";", "'", "\"", "-", "(", ")", "@"
        ).joinToString(separator = "")

        private const val SPACE = " "
    }
}
