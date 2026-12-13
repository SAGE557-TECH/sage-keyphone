package com.sage.keyphone.ui.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.PermissionState
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.logic.WAVEFORM_BARS
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import java.util.Locale

/**
 * 录音界面：中键开/停，真的在用麦克风录 m4a。
 * 波形来自 MediaRecorder 每秒十次上报的真实振幅，不是随机数。
 */
@Composable
fun RecorderScreen(ui: UiState) {
    val status = when {
        ui.recorderRunning -> "录音中"
        ui.recordReady -> "待机"
        ui.recorderPermission == PermissionState.DENIED -> "无权限"
        else -> "待机"
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Mono(
            text = "录音  $status",
            size = lcdSp(11f),
            color = if (ui.recorderRunning) ScreenInk else ScreenDim,
            weight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Mono(recorderClock(ui.recorderMs), lcdSp(26f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        WaveformBars(
            values = ui.waveform,
            modifier = Modifier.fillMaxWidth(0.9f).height(56.dp)
        )
        // 只留一句状态说明：开始、停止、进列表这些动作底部软键已经写出来了，
        // 页面上再列一遍「中键开始 左看列表 右返回」只是重复。
        val tip = when {
            ui.recorderRunning -> "开始说话"
            ui.recorderPermission == PermissionState.DENIED -> "需麦克风权限，请在设置里开启"
            else -> null
        }
        if (tip != null) {
            Spacer(Modifier.height(10.dp))
            Mono(tip, lcdSp(9f), ScreenDim)
        }
    }
}

/**
 * 波形：以中线为基准上下跳动的竖线。
 * 数据不足一格时靠右排列，这样刚开始录也能看到「声音从右边进来」。
 */
@Composable
private fun WaveformBars(values: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val centerY = size.height / 2f
        drawLine(
            color = ScreenInk.copy(alpha = 0.25f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = 1f
        )
        if (values.isEmpty()) return@Canvas
        val step = size.width / WAVEFORM_BARS
        val barWidth = step * 0.5f
        val offset = WAVEFORM_BARS - values.size
        values.forEachIndexed { index, value ->
            // 留 0.04 的底：完全没有输入时也画一根细线，屏幕不会看起来是坏的
            val half = size.height / 2f * value.coerceIn(0.04f, 1f)
            val x = (offset + index) * step + step / 2f
            drawLine(
                color = ScreenInk.copy(alpha = 0.85f),
                start = Offset(x, centerY - half),
                end = Offset(x, centerY + half),
                strokeWidth = barWidth
            )
        }
    }
}

/**
 * 录音列表：读应用目录下的真实文件，新的在前。
 * 中键播放/停止，左软键删除（需再按一次确认），右软键返回。
 */
@Composable
fun RecorderListScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono(
            text = if (ui.recordingDeleteArmed) "再按一次确认删除" else "录音列表 ${ui.recordings.size} 条",
            size = lcdSp(10f),
            color = if (ui.recordingDeleteArmed) ScreenInk else ScreenDim,
            weight = if (ui.recordingDeleteArmed) FontWeight.Bold else FontWeight.Normal
        )
        Spacer(Modifier.height(4.dp))
        if (ui.recordings.isEmpty()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Mono("还没有录音", lcdSp(12f), ScreenDim)
                Spacer(Modifier.height(6.dp))
                Mono("回到录音页按中键开始", lcdSp(9f), ScreenDim)
            }
        } else {
            EvenList(
                itemCount = ui.recordings.size,
                selectedIndex = ui.recordingIndex,
                modifier = Modifier.weight(1f)
            ) { index, slot ->
                val clip = ui.recordings[index]
                val playing = ui.recordingPlaying == index
                // 单行显示：EvenList 的行高只够一行
                ValueRow(
                    title = if (playing) "▶ ${clip.name}" else clip.name,
                    value = if (clip.durationMs > 0L) clipClock(clip.durationMs) else "--:--",
                    selected = index == ui.recordingIndex,
                    modifier = slot
                )
            }
        }
    }
}

/** 录音计时显示到百分秒，和秒表同一套观感 */
private fun recorderClock(ms: Long): String {
    val total = ms.coerceAtLeast(0L)
    val seconds = total / 1000L
    val hundredths = (total % 1000L) / 10L
    return String.format(
        Locale.US,
        "%02d:%02d.%02d",
        seconds / 60L,
        seconds % 60L,
        hundredths
    )
}

/** 列表里的时长只到秒，一行放得下 */
private fun clipClock(ms: Long): String {
    val seconds = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)
}
