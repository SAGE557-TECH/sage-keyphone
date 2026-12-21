package com.sage.keyphone.util

import android.icu.util.ChineseCalendar
import java.util.Calendar

/**
 * 农历换算（v1.3.3）：给日历格子里的小字用。
 *
 * 不自带 1900~2100 的压缩表：Android 从 API 24 起系统里就有 ICU 的 [ChineseCalendar]，
 * 本项目 minSdk 正好是 24，直接用它算，比自己维护一张表可靠得多，也不会写错闰月。
 */
object Lunar {

    private val MONTH_NAMES = arrayOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")
    private val DIGITS = arrayOf("一", "二", "三", "四", "五", "六", "七", "八", "九", "十")

    /** 公历 (年, 月 1..12, 日) 对应的农历月名，如「冬月」「闰六月」 */
    fun monthName(year: Int, month: Int, day: Int): String {
        val (m, leap) = monthOf(year, month, day)
        return (if (leap) "闰" else "") + MONTH_NAMES[(m - 1).coerceIn(0, 11)] + "月"
    }

    /** 农历日名：初一…三十 */
    fun dayName(year: Int, month: Int, day: Int): String {
        val d = dayOfMonth(year, month, day)
        return when (d) {
            1 -> "初一"
            // 修：原实现三处整体错一位——2..10 取 DIGITS[d-2]（d=2 得「初一」、d=10 得「初九」）、
            // 12..19 取 d-12、22..29 取 d-22；正确序号分别是 d-1 / d-11 / d-21
            in 2..10 -> "初" + DIGITS[d - 1]  // 2→二 … 10→十
            11 -> "十一"
            in 12..19 -> "十" + DIGITS[d - 11] // 12→二 … 19→九
            20 -> "二十"
            21 -> "廿一"
            in 22..29 -> "廿" + DIGITS[d - 21] // 22→二 … 29→九
            else -> "三十"
        }
    }

    /**
     * 格子里的那行小字：初一显示月名（「冬月」「闰六月」），其余显示日名（「初五」）。
     * 这样一眼能看出一个农历月从哪天开始，比每天都要换算「今天几号」直观。
     * 修：以前把「闰」前缀去掉了，闰六月初一和六月初一显示成同一个词。
     */
    fun cellLabel(year: Int, month: Int, day: Int): String {
        val d = dayOfMonth(year, month, day)
        return if (d == 1) monthName(year, month, day) else dayName(year, month, day)
    }

    private fun calendarOf(year: Int, month: Int, day: Int): ChineseCalendar {
        val solar = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 12, 0, 0)
        }
        val cc = ChineseCalendar()
        cc.timeInMillis = solar.timeInMillis
        return cc
    }

    /** 返回 (农历月 1..12, 是否闰月) */
    private fun monthOf(year: Int, month: Int, day: Int): Pair<Int, Boolean> {
        val cc = calendarOf(year, month, day)
        val m = cc.get(ChineseCalendar.MONTH) + 1
        val leap = cc.get(ChineseCalendar.IS_LEAP_MONTH) == 1
        return m to leap
    }

    private fun dayOfMonth(year: Int, month: Int, day: Int): Int =
        calendarOf(year, month, day).get(ChineseCalendar.DAY_OF_MONTH)
}
