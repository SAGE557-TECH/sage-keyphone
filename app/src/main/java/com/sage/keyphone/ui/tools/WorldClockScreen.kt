package com.sage.keyphone.ui.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.logic.localClockText
import com.sage.keyphone.logic.worldTimes
import com.sage.keyphone.ui.HairLine
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import kotlinx.coroutines.delay

/**
 * 世界时间：四城对照。
 * 修：原来固定 30 秒刷新，若 12:00:59 进来，显示的 12:00 会拖到 12:01:29 才变；
 * 改为对齐到整分边界（每过一分钟立即刷新），分钟显示不再滞后。
 */
@Composable
fun WorldClockScreen(ui: UiState) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            val wait = 60_000L - (System.currentTimeMillis() % 60_000L) + 40L
            delay(wait)
        }
    }
    val times = worldTimes(now)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mono("世界时间", lcdSp(10f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono("本机 ${localClockText(now)}", lcdSp(11f), ScreenInk, FontWeight.Bold)
        }
        Spacer(Modifier.height(3.dp))
        HairLine()
        Spacer(Modifier.height(2.dp))
        times.forEachIndexed { index, item ->
            ListRow(
                title = item.city,
                subtitle = "${item.time}  ${item.date}",
                selected = index == ui.worldIndex
            )
        }
    }
}
