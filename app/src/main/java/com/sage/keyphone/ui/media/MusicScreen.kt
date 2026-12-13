package com.sage.keyphone.ui.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import java.util.Locale

/**
 * 音乐列表：读系统媒体库里的音频（MediaStore.Audio）。
 * 只显示歌名与艺术家——按键机的屏幕一行放不下专辑和码率这些，
 * 老人需要的是「这首歌叫什么、谁唱的」。
 *
 * v1.2.0：恢复 T9 搜索。数字键直接按歌名的拼音索引过滤（「童话」按 8 4 6 2 也能搜到），
 * 右软键逐字退格；有过滤条件时列表与光标都只在这批结果里走。
 */
@Composable
fun MusicListScreen(ui: UiState) {
    val visible = ui.visibleMusic
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("音乐", lcdSp(10f), ScreenDim)
            if (ui.musicQuery.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                // 搜索条件直接摆出来：按键机没有输入框，用户得知道自己刚按了什么
                Mono("搜 ${ui.musicQuery}", lcdSp(10f), ScreenInk, FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            Mono(
                if (ui.musicQuery.isEmpty()) "${ui.musicTracks.size} 首" else "${visible.size} 首",
                lcdSp(9f),
                ScreenDim
            )
        }
        Spacer(Modifier.height(4.dp))
        when {
            !ui.mediaReady -> MediaPermissionHint()
            ui.musicTracks.isEmpty() ->
                MediaEmptyHint("没有找到音乐", "本机媒体库里没有音频文件")
            visible.isEmpty() ->
                MediaEmptyHint("没有匹配的歌", "右软键退格，改一下数字")
            else -> LcdList(
                itemCount = visible.size,
                selectedIndex = ui.songIndex,
                modifier = Modifier.weight(1f)
            ) { index ->
                val track = visible[index]
                ListRow(
                    title = track.name,
                    subtitle = track.detail,
                    selected = index == ui.songIndex
                )
            }
        }
    }
}

/**
 * 播放界面：真的在放这首歌，进度来自 MediaPlayer 的真实位置。
 * 确认键暂停/继续，上下键切歌，左右键按 10 秒为单位调进度（与视频播放页一致）。
 */
@Composable
fun MusicPlayerScreen(ui: UiState) {
    // 读「正在播放」而不是列表光标：歌在后台放着，列表光标可能已经翻到别处
    val track = ui.playingSong
    if (track == null) {
        MediaEmptyHint("没有可播放的音乐", "返回列表重新选择")
        return
    }
    val duration = ui.musicDurationMs.coerceAtLeast(1L)
    val progress = (ui.musicProgressMs.toFloat() / duration).coerceIn(0f, 1f)
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Mono("音乐  ${ui.musicIndex + 1}/${ui.musicTracks.size}", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(8.dp))
        // 歌名可能很长，两行也放不下就交由系统省略号处理，宁可截断也不缩字号
        Mono(track.name, lcdSp(15f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        Mono(track.detail, lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(6.dp))
        Mono(if (ui.musicPlaying) "▶ 播放中" else "‖ 已暂停", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(12.dp))
        ProgressBar(progress = progress, modifier = Modifier.fillMaxWidth(0.86f))
        Spacer(Modifier.height(6.dp))
        // 左边是当前位置（按左右键会跟着跳），右边是总时长
        Row(
            modifier = Modifier.fillMaxWidth(0.86f),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Mono(clockText(ui.musicProgressMs), lcdSp(9f), ScreenInk, FontWeight.Bold)
            Mono(clockText(duration), lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(10.dp))
        // 两行按键说明：一行一个动作，避免老人把「切歌」和「跳进度」按混
        Mono("◀▶  快退 / 快进 10 秒", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(2.dp))
        Mono("▲▼  上一首 / 下一首", lcdSp(9f), ScreenDim)
    }
}

/** 进度条：轨道 + 已播部分 + 一个圆点，全部用 Canvas 画，不依赖任何图片 */
@Composable
internal fun ProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.height(12.dp)) {
        val barHeight = size.height * 0.34f
        val top = (size.height - barHeight) / 2f
        drawRect(
            color = ScreenInk.copy(alpha = 0.16f),
            topLeft = Offset(0f, top),
            size = Size(size.width, barHeight)
        )
        drawRect(
            color = ScreenInk.copy(alpha = 0.75f),
            topLeft = Offset(0f, top),
            size = Size(size.width * progress, barHeight)
        )
        drawCircle(
            color = ScreenInk,
            radius = size.height * 0.24f,
            center = Offset(size.width * progress, size.height / 2f)
        )
    }
}

/** 毫秒转 m:ss，与按键机上的播放器读数一致 */
internal fun clockText(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", total / 60L, total % 60L)
}
