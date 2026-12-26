package com.sage.keyphone.ui.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.util.TvChannel

/**
 * 看电视 · 选台（v1.4.1，频道数据来自 assets/tv_channels.json）。
 *
 * 60 个频道：央视 1~17 / 5+ / 4K / 剧场，各地卫视，成都本地台。
 * 上下键选台，OK 或点一行 → 进 [TvPlayerActivity] 横屏全屏播放直播网页；
 * 返回回主菜单。频道列表只加载一次，滚动到当前选中项由 LcdList 负责。
 */
@Composable
fun TvScreen(ui: UiState) {
    val channels = ui.tvChannels
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("看电视", lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono(
                if (channels.isEmpty()) "没有频道" else "共 ${channels.size} 台 · 第 ${ui.tvChannelIndex + 1} 台",
                lcdSp(8.5f),
                ScreenDim
            )
        }
        Spacer(Modifier.height(3.dp))
        if (channels.isEmpty()) {
            Mono("频道表读不出来（assets/tv_channels.json 缺失）", lcdSp(10f), ScreenDim)
        } else {
            LcdList(
                itemCount = channels.size,
                selectedIndex = ui.tvChannelIndex.coerceIn(0, channels.size - 1),
                modifier = Modifier.weight(1f)
            ) { index ->
                val channel = channels[index]
                ListRow(
                    title = "${index + 1}  ${channel.label}",
                    subtitle = "${channelKind(channel)} · 点击全屏播放",
                    selected = index == ui.tvChannelIndex
                )
            }
        }
        Mono("上下选台 · OK / 点一行 → 横屏全屏播放 · 红键退出", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

private fun channelKind(channel: TvChannel): String = when {
    channel.name.startsWith("CCTV") || channel.name.startsWith("CETV") -> "央视"
    channel.name.endsWith("卫视") -> "卫视"
    else -> "地方台"
}
