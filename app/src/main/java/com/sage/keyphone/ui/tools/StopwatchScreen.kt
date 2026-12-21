package com.sage.keyphone.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import android.os.SystemClock
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.logic.formatStopwatch
import com.sage.keyphone.logic.stopwatchElapsed
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import kotlinx.coroutines.delay

/** 秒表：50ms 刷新一次显示。运行中才起协程，暂停即取消，避免后台空转 */
@Composable
fun StopwatchScreen(ui: UiState) {
    // 修：以前用 System.currentTimeMillis（墙上时钟）计时，用户手动改时间或系统自动校时
    // 会让秒表突然快进/倒退甚至变负数。改用开始就单调递增的 elapsedRealtime
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(ui.stopwatchRunning) {
        while (ui.stopwatchRunning) {
            now = SystemClock.elapsedRealtime()
            delay(50L)
        }
    }
    val elapsed = stopwatchElapsed(
        baseMs = ui.stopwatchBaseMs,
        startedAt = ui.stopwatchStartedAt,
        running = ui.stopwatchRunning,
        now = now
    )
    val status = when {
        ui.stopwatchRunning -> "计时中"
        elapsed > 0L -> "已暂停"
        else -> "待开始"
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Mono("秒表", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(10.dp))
        Mono(formatStopwatch(elapsed), lcdSp(32f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Mono(status, lcdSp(9f), ScreenDim)
    }
}
