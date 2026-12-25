package com.sage.keyphone.ui.shortcuts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.pointerInput
import com.sage.keyphone.ui.LocalDisplayTouch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.CONTROL_ROWS
import com.sage.keyphone.logic.ControlRow
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.HairLine
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 控制中心（待机按 ↑ 进入），v1.3.2 改成 **4 列 × 2 行方格**：
 *
 * ```
 * 情景模式   音量    亮度    音乐
 * WiFi     手电筒   字体    闹钟
 * ```
 *
 * 为什么换掉原来的九行列表：飞行模式、蓝牙、移动数据这三行第三方应用根本改不了，
 * 按下去只会跳到系统页，对老人就是「按一下就不知道跑哪去了」。换成方格后信息密度更高，
 * 一屏八个都看得见，也不再需要留一行小字解释「这行是换档还是去设置」。
 *
 * 按键语义也跟着简化：**方向键只移动光标，取值一律靠 OK 当场切换**。
 * 方格布局里「左右」既可能是移动也可能是调值，混在一起老人分不清。
 */
@Composable
fun ControlCenterScreen(ui: UiState) {
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("控制中心", lcdSp(10f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono(actionHint(ui.controlIndex), lcdSp(8.5f), ScreenDim)
        }
        Spacer(Modifier.height(2.dp))
        HairLine()
        Spacer(Modifier.height(3.dp))
        Column(Modifier.weight(1f)) {
            for (row in 0 until 2) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    for (col in 0 until ControlRow.COLUMNS) {
                        val index = row * ControlRow.COLUMNS + col
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(2.dp)
                        ) {
                            ControlCell(
                                title = CONTROL_ROWS[index],
                                value = valueOf(ui, index),
                                selected = index == ui.controlIndex,
                                enabled = available(ui, index),
                                onClick = { touch.onRowTap(index) }
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Mono("方向键移动 · OK 切换", lcdSp(8f), ScreenDim)
    }
}

@Composable
private fun ControlCell(
    title: String,
    value: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit = {}
) {
    val textColor = when {
        selected -> ScreenLight
        enabled -> ScreenInk
        else -> ScreenDim.copy(alpha = 0.55f)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(title) { detectTapGestures(onTap = { onClick() }) }
            .background(if (selected) ScreenInk else Color.Transparent, RoundedCornerShape(6.dp))
            .border(
                1.dp,
                if (selected) ScreenInk else ScreenInk.copy(alpha = 0.20f),
                RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Mono(
            text = title,
            size = lcdSp(8.5f),
            color = if (selected) ScreenLight.copy(alpha = 0.78f) else ScreenDim,
            align = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(3.dp))
        Mono(
            text = value,
            size = lcdSp(11f),
            color = textColor,
            weight = FontWeight.Bold,
            align = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/** 这一格在当前机器上是否可用（没有闪光灯时手电筒置灰，表示「看到了但用不了」） */
private fun available(ui: UiState, index: Int): Boolean = when (index) {
    ControlRow.TORCH -> ui.torchAvailable
    ControlRow.ALARM -> ui.alarmAvailable
    else -> true
}

/** 光标所在格的按键说明：只有 WiFi 和闹钟会跳出本应用，提前讲清楚 */
private fun actionHint(index: Int): String = when (index) {
    ControlRow.WIFI, ControlRow.ALARM -> "OK 去设置"
    else -> "OK 切换"
}

/**
 * 每格下方的取值文案。
 * 方格只有四分之一屏宽，所以一律用最短的说法：歌名在这里放不下，只写播放状态。
 */
private fun valueOf(ui: UiState, index: Int): String = when (index) {
    ControlRow.PROFILE -> ui.profile.label
    ControlRow.VOLUME -> if (ui.volumeMuted) "静音" else "${ui.volumeLevel}/${ui.volumeMax}"
    ControlRow.BRIGHTNESS -> "${ui.brightness} 档"
    // 音乐格只用符号：格子太窄，写歌名会被截断，写「播放/暂停」又和图标重复。
    // ♪ 未选歌、▶ 正在放、‖ 暂停——三个符号一眼能分清
    ControlRow.MUSIC -> {
        val song = ui.playingSong
        when {
            song == null -> "♪"
            ui.musicPlaying -> "▶"
            else -> "‖"
        }
    }
    ControlRow.WIFI -> if (ui.wifiOn) "开" else "关"
    ControlRow.TORCH -> when {
        !ui.torchAvailable -> "不支持"
        ui.torchOn -> "开"
        else -> "关"
    }
    ControlRow.FONT -> ui.uiScale.label
    // 读系统闹钟要权限，这里不假装显示时间，只做入口；
    // 精简 ROM 没有任何闹钟应用时置灰写「无应用」，别让用户按了以为坏了
    else -> if (ui.alarmAvailable) "查看" else "无应用"
}
