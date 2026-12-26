package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.Changelog
import com.sage.keyphone.logic.SCREEN_TIMEOUT_LABELS
import com.sage.keyphone.logic.SETTING_CATEGORIES
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.onOff
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 设置分类列表。每个分类下是独立界面，避免把所有开关堆在一页里。
 * 右侧摘要直接显示当前取值，不进子页也能看到状态。
 */
@Composable
fun SettingsMenuScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("设置", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = SETTING_CATEGORIES.size,
            selectedIndex = ui.settingsIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            ValueRow(
                title = SETTING_CATEGORIES[index],
                value = settingCategorySummary(index, ui),
                selected = index == ui.settingsIndex,
                modifier = slot
            )
        }
    }
}

private fun settingCategorySummary(index: Int, ui: UiState): String = when (index) {
    0 -> "音${onOff(ui.soundEnabled)}  振${onOff(ui.effectiveVibrate)}"
    1 -> ui.profile.label
    2 -> "亮度${ui.effectiveBrightness}  ${SCREEN_TIMEOUT_LABELS[ui.timeoutIndex]}"
    3 -> "WiFi ${if (ui.network.wifiConnected) "已连" else "未连"}"
    4 -> {
        // 读不到电量时说「--」，不显示一个不存在的数字
        val percent = if (ui.batteryPercent >= 0) "${ui.batteryPercent}%" else "--"
        if (ui.powerSaving) "省电中  $percent" else "电量 $percent"
    }
    // v1.2.0 新增：语音播报总开关，一眼看出开没开
    5 -> onOff(ui.ttsEnabled)
    // 存储与关于从主菜单下沉到这里，摘要仍然直接给最有用的那一项
    6 -> {
        // v1.4.0 修复：ui.storage 初始全 0，没读过就显示「可用 0.0G」（用户报的 0.0GB bug）。
        // 未读完时如实写「读取中」，读完再显示真实可用空间
        if (ui.storage.totalBytes <= 0L) {
            "读取中"
        } else {
            val freeGb = ui.storage.availableBytes / 1024.0 / 1024.0 / 1024.0
            "可用 " + String.format(java.util.Locale.US, "%.1fG", freeGb)
        }
    }
    7 -> Changelog.currentVersion
    // 无障碍摘要要能一眼看出「开了没有」，待机下方向键能不能拉通知全看这一项
    8 -> when {
        ui.accessibilityConnected -> "已开启"
        ui.accessibilityEnabled -> "未连接"
        else -> "未开启"
    }
    // v1.3.2：常用联系人摘要——之前这里落到 else 直接显示版本号，看着像出了 bug
    9 -> if (ui.quickContacts.isEmpty()) "未设置" else "已设 ${ui.quickContacts.size} 个"
    // v1.3.8：数据备份
    10 -> "导出 / 导入"
    // v1.4.1：快速通话后台设置摘要（一眼看出开没开、等多久）
    11 -> if (!ui.wxCallEnabled) "已关闭"
    else "已开启 · ${com.sage.keyphone.util.WxCallSettings.delayLabel(ui.wxCallDelayIndex)}"
    // 新增分类忘了补分支时给空串，不要拿版本号兜底：那会让人以为某项变成「v1.3.2」了
    else -> ""
}
