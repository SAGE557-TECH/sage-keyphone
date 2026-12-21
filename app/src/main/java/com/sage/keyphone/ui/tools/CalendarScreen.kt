package com.sage.keyphone.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.util.Lunar
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import java.util.Calendar

private val WEEK_HEADERS = listOf("日", "一", "二", "三", "四", "五", "六")

/**
 * 日历：当月网格 + 今天高亮。
 * 只用 java.util.Calendar，不引 java.time，避免 minSdk 24 的 desugaring。
 */
@Composable
fun CalendarScreen(ui: UiState) {
    val today = Calendar.getInstance()
    val year = if (ui.calendarYear == 0) today.get(Calendar.YEAR) else ui.calendarYear
    val month = if (ui.calendarMonth == 0) today.get(Calendar.MONTH) + 1 else ui.calendarMonth

    val firstDay = Calendar.getInstance().apply {
        clear()
        set(year, month - 1, 1)
    }
    // Calendar 的 DAY_OF_WEEK 以周日为 1，正好对应表头顺序
    val offset = firstDay.get(Calendar.DAY_OF_WEEK) - 1
    val dayCount = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH)
    val cells = ArrayList<Int>(42)
    repeat(offset) { cells.add(0) }
    for (day in 1..dayCount) cells.add(day)
    // 固定补到 42 格（6 行）：不留空时每月行数不一样，左右翻月格子高度会跟着跳
    while (cells.size < 42) cells.add(0)

    val isThisMonth = today.get(Calendar.YEAR) == year && today.get(Calendar.MONTH) + 1 == month
    val todayDay = today.get(Calendar.DAY_OF_MONTH)
    val todayYear = today.get(Calendar.YEAR)
    val todayMonth = today.get(Calendar.MONTH) + 1

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mono("${year}年${month}月", lcdSp(12f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            // 顶部农历：看当月时显示今天的农历；翻到别的月份时不能还写「今天」的
            // （以前的 bug：翻到去年 8 月，右上角仍显示今天的「农历冬月 初六」）。
            // 其他月份显示「该月 1 号」的农历日期，随翻月一起变。
            val lunarText = if (isThisMonth) {
                "农历${Lunar.monthName(todayYear, todayMonth, todayDay)}" +
                    " ${Lunar.dayName(todayYear, todayMonth, todayDay)}"
            } else {
                "农历${Lunar.monthName(year, month, 1)} ${Lunar.dayName(year, month, 1)}"
            }
            Mono(lunarText, lcdSp(9.5f), ScreenInk, FontWeight.Bold)
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth()) {
            WEEK_HEADERS.forEach { label ->
                Mono(
                    text = label,
                    lcdSp(9f),
                    ScreenDim,
                    modifier = Modifier.weight(1f),
                    align = TextAlign.Center
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().weight(1f)) {
                week.forEach { day ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (day > 0) {
                            val isToday = isThisMonth && day == todayDay
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (isToday) {
                                    // 圆圈尺寸跟着文字走，不再写死 24dp——否则界面缩放调大后数字会顶出圆圈
                                    Box(
                                        modifier = Modifier
                                            .background(ScreenInk, CircleShape)
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Mono(day.toString(), lcdSp(8f), ScreenLight, FontWeight.Bold, lineHeight = lcdSp(9f))
                                    }
                                } else {
                                    // 6 行均分后每格很矮，10f + 小字合计约 50px，已顶到 52px 的行高边缘，
                                    // 底部小字被裁成一条边——各降一档才留得出余量
                                    Mono(day.toString(), lcdSp(9f), ScreenInk, lineHeight = lcdSp(10f))
                                }
                                // 农历小字：初一显示月名，其余显示日名；界面缩放调大时仍留得出这一行
                                Mono(
                                    text = Lunar.cellLabel(year, month, day),
                                    size = lcdSp(6f),
                                    color = ScreenDim,
                                    lineHeight = lcdSp(7f)
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Mono("左右:换月  上下:换年  OK:回今天", lcdSp(8f), ScreenDim)
    }
}
