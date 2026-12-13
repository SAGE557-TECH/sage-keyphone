package com.sage.keyphone.ui.shortcuts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.CONTROL_ROWS
import com.sage.keyphone.logic.CONTROL_ROW_COUNT
import com.sage.keyphone.logic.ControlRow
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.HairLine
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 控制中心（待机按 ↑ 进入），九行顺序：
 * 飞行模式、情景模式、音量、亮度、音乐、WiFi、蓝牙、数据、手电筒。
 *
 * 每一行的取值都来自系统真值：读不到就写「需权限」「不支持」，不画假开关。
 * 本机能改的（情景模式、音量、亮度、音乐）按下去当场变；
 * 只有系统能改的（飞行模式、WiFi、蓝牙、数据）按下去送到系统面板，
 * 顶部右侧那行小字会提前说明这一行现在是「◀▶ 换档」还是「OK 去设置」。
 */
@Composable
fun ControlCenterScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("控制中心", lcdSp(11f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono(actionHint(ui.controlIndex), lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        HairLine()
        // 九行必须一屏全放得下：用等分高度而不是 EvenList，
        // 后者在放不下时会改成滚动，最后一行被裁掉半截——老人不会想到还能滚，
        // 只会以为手电筒根本不存在。等分之后每行高度 = 可用高度 / 9，永远不会溢出。
        Column(Modifier.weight(1f)) {
            repeat(CONTROL_ROW_COUNT) { index ->
                ValueRow(
                    title = CONTROL_ROWS[index],
                    value = valueOf(ui, index),
                    selected = index == ui.controlIndex,
                    dense = true,
                    // 没有闪光灯、蓝牙读不到时这一行变灰：表示「看到了但用不了」
                    muted = !available(ui, index),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

/** 这一行在当前机器上是否可用 */
private fun available(ui: UiState, index: Int): Boolean = when (index) {
    ControlRow.TORCH -> ui.torchAvailable
    ControlRow.BLUETOOTH -> ui.bluetoothReadable
    else -> true
}

/**
 * 光标所在行的按键说明。
 * 九行里有一半只能跳系统面板，不提前写清楚，用户会以为▲▼把这一行的开关按坏了。
 */
private fun actionHint(index: Int): String = when (index) {
    ControlRow.AIRPLANE -> "OK 去设置"
    ControlRow.PROFILE -> "◀▶ 换模式"
    ControlRow.VOLUME -> "◀▶ 音量"
    ControlRow.BRIGHTNESS -> "◀▶ 亮度"
    ControlRow.MUSIC -> "◀▶ 切歌"
    ControlRow.WIFI -> "OK 去设置"
    ControlRow.BLUETOOTH -> "OK 去设置"
    ControlRow.MOBILE_DATA -> "OK 去设置"
    else -> ""
}

/**
 * 每行右侧的取值文案。
 * 音乐行显示歌名而不是「开/关」：老人要的是「现在放的是哪首」，
 * 有没有声音听得到，不必再写一遍。
 */
private fun valueOf(ui: UiState, index: Int): String = when (index) {
    ControlRow.AIRPLANE -> if (ui.airplaneMode) "开" else "关"
    ControlRow.PROFILE -> ui.profile.label
    // 0/15 这样的真实读数比「大/中/小」有用；静音时直接写静音
    ControlRow.VOLUME -> if (ui.volumeMuted) "静音" else "${ui.volumeLevel}/${ui.volumeMax}"
    ControlRow.BRIGHTNESS -> "${ui.brightness} 档"
    ControlRow.MUSIC -> {
        val song = ui.playingSong
        when {
            song == null -> "未选歌"
            ui.musicPlaying -> "▶ ${song.name}"
            else -> "‖ ${song.name}"
        }
    }
    ControlRow.WIFI -> if (ui.wifiOn) "开" else "关"
    ControlRow.BLUETOOTH -> when {
        !ui.bluetoothReadable -> "需权限"
        ui.bluetoothOn -> "开"
        else -> "关"
    }
    ControlRow.MOBILE_DATA -> if (ui.mobileDataOn) "开" else "关"
    else -> when {
        !ui.torchAvailable -> "不支持"
        ui.torchOn -> "开"
        else -> "关"
    }
}
