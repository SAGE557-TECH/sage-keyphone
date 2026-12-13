package com.sage.keyphone.ui.media

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.MEDIA_ITEMS
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/** 多媒体子菜单：音乐/录音/视频/图库/相机，五项均分一屏 */
@Composable
fun MediaMenuScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("多媒体", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = MEDIA_ITEMS.size,
            selectedIndex = ui.mediaIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            ValueRow(
                title = MEDIA_ITEMS[index],
                value = mediaSummary(index, ui),
                selected = index == ui.mediaIndex,
                modifier = slot
            )
        }
    }
}

/**
 * 右侧摘要让用户不进去也能看到状态，避免每项都点一遍。
 * 数量是进过对应界面后读到的真实条数：没进过就是 0，不是写死的演示数字。
 */
private fun mediaSummary(index: Int, ui: UiState): String = when (index) {
    0 -> when {
        ui.musicPlaying -> "播放中"
        ui.musicTracks.isEmpty() -> "未读取"
        else -> "${ui.musicTracks.size} 首"
    }
    1 -> "${ui.recordings.size} 条录音"
    2 -> if (ui.videos.isEmpty()) "未读取" else "${ui.videos.size} 个"
    3 -> if (ui.galleryCount == 0) "未读取" else "${ui.galleryCount} 张"
    else -> "模拟取景"
}
