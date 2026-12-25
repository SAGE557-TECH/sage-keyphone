package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.util.TTSManager

/**
 * 语音播报设置（v1.2.0）。
 *
 * 两行：总开关、引擎状态。
 * 引擎状态是只读的——它能告诉用户「为什么开了还是不出声」：
 * 精简 ROM 常把 Pico TTS 一并删掉，这时开关是开的，但系统里根本没有语音引擎，
 * 显示「本机无语音引擎」比让用户反复按开关有用得多。
 */
@Composable
fun TtsSettingsScreen(ui: UiState) {
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Mono("语音播报", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        // 开关开着时状态是对象里的实时值：Compose 在每次重组时读一次即可，
        // 开关动作本身会触发重组，所以刚打开的那一下能立刻从「初始化中」变成「就绪」
        val engine = when {
            !ui.ttsEnabled -> "已关闭"
            TTSManager.state == TTSManager.State.READY -> "就绪"
            TTSManager.state == TTSManager.State.INITIALIZING -> "初始化中"
            TTSManager.state == TTSManager.State.UNAVAILABLE -> "本机无语音引擎"
            else -> "已关闭"
        }
        EvenList(
            itemCount = 2,
            selectedIndex = ui.ttsIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            if (index == 0) {
                ValueRow(
                    title = "语音播报",
                    value = if (ui.ttsEnabled) "开" else "关",
                    selected = ui.ttsIndex == 0,
                    modifier = slot,
                    toggle = ui.ttsEnabled,
                    onToggle = { touch.onRowTap(0) }
                )
            } else {
                ValueRow(
                    title = "引擎状态",
                    value = engine,
                    selected = ui.ttsIndex == 1,
                    muted = true,
                    modifier = slot
                )
            }
        }
        // 一行说明：播报只在几个明确场景出声，不让用户担心「会不会一直念」
        Mono("整点、主菜单、拨号、联系人与短信会出声", lcdSp(8.5f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}
