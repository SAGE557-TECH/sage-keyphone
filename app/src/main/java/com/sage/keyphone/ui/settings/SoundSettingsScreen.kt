package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.RINGTONE_NAMES
import com.sage.keyphone.logic.SOUND_ROW_COUNT
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.onOff
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 声音与振动。行数不多，但行高随缩放档位变化，
 * 外层照样交给 LcdList 兜住，小屏特大档也不会被裁。
 */
@Composable
fun SoundSettingsScreen(ui: UiState) {
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Mono("声音与振动", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = SOUND_ROW_COUNT,
            selectedIndex = ui.soundMenuIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            when (index) {
                0 -> ValueRow(
                    "按键音", onOff(ui.soundEnabled), ui.soundMenuIndex == 0, modifier = slot,
                    toggle = ui.soundEnabled,
                    onToggle = { touch.onRowTap(0) }
                )
                // 省电模式强制关振动，标出来避免用户以为开关失灵
                1 -> ValueRow(
                    title = "振动",
                    value = if (ui.powerSaving) "省电中" else onOff(ui.vibrateEnabled),
                    selected = ui.soundMenuIndex == 1,
                    muted = ui.powerSaving,
                    modifier = slot,
                    toggle = ui.vibrateEnabled,
                    onToggle = { touch.onRowTap(1) },
                    toggleEnabled = !ui.powerSaving
                )
                2 -> ValueRow(
                    "电话铃声", RINGTONE_NAMES[ui.ringtoneCall] + " ◀▶",
                    ui.soundMenuIndex == 2, modifier = slot
                )
                else -> ValueRow(
                    "短信铃声", RINGTONE_NAMES[ui.ringtoneSms] + " ◀▶",
                    ui.soundMenuIndex == 3, modifier = slot
                )
            }
        }
        Mono("确认键试听当前铃声", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}
