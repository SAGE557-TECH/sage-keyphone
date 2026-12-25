package com.sage.keyphone.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.BRIGHTNESS_MAX
import com.sage.keyphone.logic.DISPLAY_ROW_COUNT
import com.sage.keyphone.logic.BRIGHTNESS_MIN
import com.sage.keyphone.logic.SCREEN_TIMEOUT_LABELS
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 显示设置。亮度只做界面遮罩模拟，不申请修改系统亮度的权限；
 * 亮屏时间同样只保存状态，不真的熄屏。
 */
@Composable
fun DisplaySettingsScreen(ui: UiState) {
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Mono("显示设置", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = DISPLAY_ROW_COUNT,
            selectedIndex = ui.displayIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            when (index) {
                0 -> ValueRow(
                    title = "亮度",
                    value = "${ui.effectiveBrightness} 档",
                    selected = ui.displayIndex == 0,
                    modifier = slot
                )
                1 -> ValueRow(
                    "亮屏时间", "${SCREEN_TIMEOUT_LABELS[ui.timeoutIndex]} ◀▶",
                    ui.displayIndex == 1, modifier = slot
                )
                2 -> ValueRow(
                    "界面缩放", ui.uiScale.label, ui.displayIndex == 2, modifier = slot
                )
                // v1.3.3：壁纸显示开关放这里；关掉后主页按纯色渲染，已选的图不删
                3 -> ValueRow(
                    "壁纸显示", if (ui.wallpaperEnabled) "开" else "关",
                    ui.displayIndex == 3, modifier = slot,
                    toggle = ui.wallpaperEnabled,
                    onToggle = { touch.onRowTap(3) }
                )
                4 -> ValueRow(
                    "选择壁纸", if (ui.wallpaperUri.isEmpty()) "默认" else "已设置（OK 选图）",
                    ui.displayIndex == 4, modifier = slot
                )
                // v1.3.4：两处布局锁——锁上后我的应用不能置顶/取消，桌面不能删/加
                5 -> ValueRow(
                    "常用页布局锁", if (ui.appListLocked) "已锁" else "未锁",
                    ui.displayIndex == 5, modifier = slot,
                    toggle = ui.appListLocked,
                    onToggle = { touch.onRowTap(5) }
                )
                else -> ValueRow(
                    "桌面布局锁", if (ui.desktopLocked) "已锁" else "未锁",
                    ui.displayIndex == 6, modifier = slot,
                    toggle = ui.desktopLocked,
                    onToggle = { touch.onRowTap(6) }
                )
            }
        }
        BrightnessBars(ui)
        Spacer(Modifier.height(4.dp))
    }
}

/** 五格亮度指示条，比纯数字直观 */
@Composable
private fun BrightnessBars(ui: UiState) {
    val scale = ui.uiScale
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mono("暗", lcdSp(8f), ScreenDim)
        Spacer(Modifier.size(3.dp))
        Canvas(
            Modifier
                .weight(1f)
                .height(8.dp)
        ) {
            val gap = 3.dp.toPx()
            val count = BRIGHTNESS_MAX - BRIGHTNESS_MIN + 1
            val cell = (size.width - gap * (count - 1)) / count
            repeat(count) { index ->
                val level = BRIGHTNESS_MIN + index
                val filled = level <= ui.effectiveBrightness
                drawRect(
                    color = if (filled) ScreenInk else ScreenInk.copy(alpha = 0.22f),
                    topLeft = Offset(index * (cell + gap), 0f),
                    size = Size(cell, size.height)
                )
            }
        }
        Spacer(Modifier.size(3.dp))
        Mono("亮", lcdSp(8f), ScreenDim)
    }
    // 缩放档位对照，让用户知道当前字号属于哪一档
    Mono(
        text = "字号 ${scale.label}  屏 ${"%.2f".format(scale.lcd)}×  键 ${"%.2f".format(scale.key)}×",
        size = lcdSp(8f),
        color = ScreenDim
    )
}
