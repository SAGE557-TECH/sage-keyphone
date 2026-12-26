package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.ACCESSIBILITY_ROW_COUNT
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 无障碍服务页（v1.1.0）。
 *
 * 这一页存在的原因很具体：主页按红键要打开系统最近任务，而 `GLOBAL_ACTION_RECENTS`
 * 只有无障碍服务能调。系统授权只能在系统设置里勾，应用这边能做的是
 * 「把状态如实显示出来 + 一个能跳到那一页的按钮 + 一个当场验证的按钮」。
 *
 * 三行分别是：只读状态、去系统设置、试一次。第一行故意不可执行——
 * 它显示的是事实，按下去不该有任何后果。
 */
@Composable
fun AccessibilitySettingsScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("无障碍服务", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = ACCESSIBILITY_ROW_COUNT,
            selectedIndex = ui.accessibilityIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            when (index) {
                0 -> ValueRow(
                    title = "服务状态",
                    value = accessibilityStatus(ui),
                    selected = ui.accessibilityIndex == 0,
                    modifier = slot
                )
                1 -> ValueRow(
                    title = "去系统设置开启",
                    value = "前往",
                    selected = ui.accessibilityIndex == 1,
                    modifier = slot
                )
                else -> ValueRow(
                    title = "试打开最近任务",
                    value = "打开",
                    selected = ui.accessibilityIndex == 2,
                    modifier = slot
                )
            }
        }
        // 说明写成两行短句：这页最需要打消的疑虑就是「会不会偷看我的屏幕」
        Mono("开启后：主页红键锁屏/通知栏 · 快速通话", lcdSp(8f), ScreenDim)
        Mono("只在微信里判断窗口并点校准好的位置", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

/**
 * 状态文案分三种，不能合并成「开/关」：
 * 勾了但服务没绑上（系统刚重启、被回收）时，用户以为开了却按不出后台，
 * 必须显示成「已授权·未连接」，他才知道该去关掉再开一次。
 */
private fun accessibilityStatus(ui: UiState): String = when {
    ui.accessibilityConnected -> "已开启"
    ui.accessibilityEnabled -> "已授权·未连接"
    else -> "未开启"
}
