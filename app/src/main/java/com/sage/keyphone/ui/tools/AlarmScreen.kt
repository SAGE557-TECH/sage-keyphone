package com.sage.keyphone.ui.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import java.util.Locale

/**
 * 闹钟：三条预设，开关与时间只改界面状态。
 * 明确不调度 AlarmManager、不申请 SCHEDULE_EXACT_ALARM、不响铃。
 */
@Composable
fun AlarmScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("闹钟", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(2.dp))
        ui.alarms.forEachIndexed { index, alarm ->
            ListRow(
                title = String.format(Locale.US, "%02d:%02d", alarm.hour, alarm.minute),
                subtitle = if (alarm.enabled) "开" else "关",
                selected = index == ui.alarmIndex
            )
        }
        Spacer(Modifier.weight(1f))
        Mono("闹钟为演示，不真实响铃", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(2.dp))
        Mono("左键改小时  右键改分钟", lcdSp(8f), ScreenDim)
    }
}
