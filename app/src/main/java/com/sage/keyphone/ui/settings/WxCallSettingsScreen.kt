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
import com.sage.keyphone.util.WxCallSettings

/**
 * 快速通话 · 后台设置（v1.4.1）。
 *
 * 六行：
 * 0. **快速通话**：总开关（MIUIx 开关，点一下 / OK 都切换）；关掉后桌面「操作」不再出现视频/语音通话
 * 1. **等待时间**：切到微信后等多久再出校准卡片 / 开始点击，OK 或左右键循环档位
 *    （0.5 / 1 / 1.5 / 2.5 秒，默认 1 秒；原来固定等 2.5 + 1.7 秒太慢，微信冷启动慢时可调大）
 * 2. **校准状态**：只读，本机 4 个位置校准是否有效（换机 / 改字体 / 微信升级后会自动失效）
 * 3. **重新校准**：清掉当前校准，下次发起通话会重新按提示点 4 个位置
 * 4. **电池优化**：加入系统电池优化白名单，避免无障碍服务在后台被 ColorOS / MIUI 省电杀掉
 * 5. **后台运行设置**：跳本应用详情页，引导开启自启动 / 后台运行 / 后台锁定
 */
@Composable
fun WxCallSettingsScreen(ui: UiState) {
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Mono("快速通话 · 后台设置", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = 6,
            selectedIndex = ui.wxCallIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            when (index) {
                0 -> ValueRow(
                    title = "快速通话",
                    value = if (ui.wxCallEnabled) "已开启" else "已关闭",
                    selected = ui.wxCallIndex == 0,
                    modifier = slot,
                    toggle = ui.wxCallEnabled,
                    onToggle = { touch.onRowTap(0) }
                )
                1 -> ValueRow(
                    title = "等待时间",
                    value = WxCallSettings.delayLabel(ui.wxCallDelayIndex),
                    selected = ui.wxCallIndex == 1,
                    modifier = slot
                )
                2 -> ValueRow(
                    title = "校准状态",
                    value = if (ui.wxCallCalibrated) "已校准" else "未校准",
                    selected = ui.wxCallIndex == 2,
                    modifier = slot,
                    muted = !ui.wxCallCalibrated
                )
                3 -> ValueRow(
                    title = "重新校准",
                    value = if (ui.wxCallCalibrated) "清除" else "无需",
                    selected = ui.wxCallIndex == 3,
                    modifier = slot,
                    muted = !ui.wxCallCalibrated
                )
                4 -> ValueRow(
                    title = "电池优化",
                    value = if (ui.batteryOptimizationIgnored) "已加入白名单" else "允许后台运行",
                    selected = ui.wxCallIndex == 4,
                    modifier = slot
                )
                else -> ValueRow(
                    title = "后台运行设置",
                    value = "去设置",
                    selected = ui.wxCallIndex == 5,
                    modifier = slot
                )
            }
        }
        Mono("等待时间：切到微信后等多久开始点（默认 1 秒）", lcdSp(8f), ScreenDim)
        Mono("后台保活：加入电池白名单 · 允许自启动 / 后台锁定", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}
