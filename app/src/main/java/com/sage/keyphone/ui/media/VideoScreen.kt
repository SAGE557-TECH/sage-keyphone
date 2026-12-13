package com.sage.keyphone.ui.media

import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import kotlinx.coroutines.delay

/** 视频列表：读系统媒体库里的视频，确认键进播放界面 */
@Composable
fun VideoListScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("视频  ${ui.videos.size} 个", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        when {
            !ui.mediaReady -> MediaPermissionHint()
            ui.videos.isEmpty() ->
                MediaEmptyHint("没有找到视频", "本机媒体库里没有视频文件")
            else -> LcdList(
                itemCount = ui.videos.size,
                selectedIndex = ui.videoIndex,
                modifier = Modifier.weight(1f)
            ) { index ->
                val item = ui.videos[index]
                ListRow(
                    title = item.name,
                    subtitle = item.detail,
                    selected = index == ui.videoIndex
                )
            }
        }
    }
}

/**
 * 视频播放界面：画面由 VideoView 真正解码播放，进度读它的真实位置。
 *
 * 播放/暂停的「意图」存在 UiState 里，这里根据意图调用 start/pause；
 * 放完由 VideoView 回调通知 ViewModel 改成暂停，界面不会一直显示「播放中」。
 * 离开界面必须 stopPlayback，否则解码器不释放，回到列表还在后台解码。
 */
@Composable
fun VideoPlayerScreen(
    ui: UiState,
    onEnded: () -> Unit,
    onSeekApplied: () -> Unit,
    onProgress: (positionMs: Long, durationMs: Long) -> Unit
) {
    val item = ui.selectedVideo
    if (item == null) {
        MediaEmptyHint("没有可播放的视频", "返回列表重新选择")
        return
    }
    var view by remember(item.uri) { mutableStateOf<VideoView?>(null) }
    var durationMs by remember(item.uri) { mutableStateOf(ui.videoDurationMs.coerceAtLeast(1L)) }
    var positionMs by remember(item.uri) { mutableStateOf(0L) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Mono(item.name, lcdSp(12f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            // 换视频时整段重建：VideoView 内部绑定了数据源，复用同一个实例换 uri 容易停在黑屏
            key(item.uri) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        VideoView(context).apply {
                            setVideoURI(item.uri)
                            setOnPreparedListener { mp ->
                                durationMs = mp.duration.toLong().coerceAtLeast(1L)
                                // 准备完成时按当前意图决定是否直接开播
                                if (ui.videoPlaying) start()
                            }
                            setOnCompletionListener { onEnded() }
                            setOnErrorListener { _, _, _ ->
                                // 编码不支持或文件损坏：交给 ViewModel 提示，返回 true 表示已处理
                                onEnded()
                                true
                            }
                        }.also { view = it }
                    },
                    update = { player ->
                        if (ui.videoPlaying) {
                            if (!player.isPlaying) player.start()
                        } else {
                            if (player.isPlaying) player.pause()
                        }
                    }
                )
            }
            // 暂停时在画面上盖一个播放标记，黑屏时分不清是暂停还是坏了
            if (!ui.videoPlaying) {
                Mono("‖ 已暂停", lcdSp(11f), Color.White, FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        val progress = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        ProgressBar(progress = progress, modifier = Modifier.fillMaxWidth(0.9f))
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(0.9f),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Mono(clockText(positionMs), lcdSp(9f), ScreenDim)
            Mono(clockText(durationMs), lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(6.dp))
        // 播放/暂停、外部播放都已经由软键表达，这里只补左右键这组进度调节
        Mono("◀▶ 快退 / 快进 10 秒", lcdSp(9f), ScreenDim)
    }

    // 位置靠轮询读，300ms 一次：进度条看起来连续，又不至于每帧都触发重组。
    // 同时把位置上报给 ViewModel——左右键的跳转要基于真实位置算。
    LaunchedEffect(item.uri, ui.videoPlaying) {
        while (true) {
            val player = view
            if (player != null && player.isPlaying) {
                val position = player.currentPosition.toLong()
                positionMs = position
                // 有些文件的头信息把时长写小了（这个测试片段报 3.3s、实际 6.3s），
                // 直接用会显示成「0:05 / 0:03」。用实测位置兜住，读数就不会自相矛盾。
                if (position > durationMs) durationMs = position
                val declared = player.duration.toLong()
                if (declared > durationMs) durationMs = declared
                onProgress(position, durationMs)
            }
            delay(300L)
        }
    }

    // 左右键的快退/快进：ViewModel 只给出目标位置，真正 seek 由持有 VideoView 的这里执行
    LaunchedEffect(ui.videoSeekTarget) {
        val target = ui.videoSeekTarget ?: return@LaunchedEffect
        view?.seekTo(target.toInt())
        // 立刻把读数挪过去，暂停状态下也能看到时间跳了
        positionMs = target
        onSeekApplied()
    }

    // 离开界面：停掉并释放解码器，声音不会跟着跑到别的界面
    DisposableEffect(item.uri) {
        onDispose { view?.stopPlayback() }
    }
}
