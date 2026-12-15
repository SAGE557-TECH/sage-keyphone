package com.sage.keyphone.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.onOff
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/** 电池页两行：电量条 + 省电开关 */
private const val BATTERY_ROW_COUNT = 2

/**
 * 电池与省电。电量读系统真实值（[com.sage.keyphone.util.BatteryStatus]），
 * 读不到时显示「--」而不是编一个数字；插着电时在百分比后标出「充电中」。
 * 省电模式会强制把亮度压到 1 档并关闭振动，这两条在状态里由 effectiveXxx 派生。
 */
@Composable
fun BatterySettingsScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("电池与省电", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        BatteryBar(ui.batteryPercent.coerceAtLeast(0))
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = BATTERY_ROW_COUNT,
            selectedIndex = ui.batteryIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            when (index) {
                0 -> ValueRow(
                    title = "省电模式",
                    // v1.3.3：省电交给系统，这里只是入口
                    value = "OK 去系统设置",
                    selected = ui.batteryIndex == 0,
                    modifier = slot
                )
                else -> ValueRow(
                    title = "剩余电量",
                    value = when {
                        ui.batteryPercent < 0 -> "--"
                        ui.batteryCharging -> "${ui.batteryPercent}% · 充电中"
                        else -> "${ui.batteryPercent}%"
                    },
                    selected = ui.batteryIndex == 1,
                    modifier = slot
                )
            }
        }
        Mono("省电开启后振动开关不可用", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

/** 电量条：外框 + 按百分比填充，颜色随电量变化 */
@Composable
private fun BatteryBar(percent: Int) {
    val ratio = (percent.coerceIn(0, 100)) / 100f
    val barColor = when {
        percent <= 20 -> ScreenInk.copy(alpha = 0.55f)
        percent <= 50 -> ScreenInk.copy(alpha = 0.75f)
        else -> ScreenInk
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(
            Modifier
                .weight(1f)
                .height(14.dp)
        ) {
            val stroke = 1.2.dp.toPx()
            drawRoundRect(
                color = ScreenInk,
                size = size,
                cornerRadius = CornerRadius(3.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
            )
            val inset = stroke + 1.5.dp.toPx()
            drawRoundRect(
                color = barColor,
                topLeft = Offset(inset, inset),
                size = Size((size.width - inset * 2) * ratio, size.height - inset * 2),
                cornerRadius = CornerRadius(1.5.dp.toPx())
            )
        }
        Spacer(Modifier.width(6.dp))
        Mono("$percent%", lcdSp(10f), ScreenInk)
    }
}
