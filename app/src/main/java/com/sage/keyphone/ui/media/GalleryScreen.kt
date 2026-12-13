package com.sage.keyphone.ui.media

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 图库列表：
 * - 未进文件夹时按 BUCKET_DISPLAY_NAME 显示文件夹（长名字跑马灯）；
 * - 进入文件夹后显示该文件夹的照片列表。
 */
@Composable
fun GalleryListScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        when {
            !ui.mediaReady -> MediaPermissionHint()
            !ui.galleryInFolder && ui.galleryFolders.isEmpty() ->
                MediaEmptyHint("没有找到相册", "本机相册里没有照片")
            ui.galleryInFolder && ui.galleryCount == 0 ->
                MediaEmptyHint("文件夹是空的", "按返回键回到文件夹列表")
            else -> {
                if (!ui.galleryInFolder) {
                    Mono("相册  ${ui.galleryFolders.size} 个文件夹", lcdSp(10f), ScreenDim)
                    Spacer(Modifier.height(4.dp))
                    LcdList(
                        itemCount = ui.galleryFolders.size,
                        selectedIndex = ui.galleryFolderIndex,
                        modifier = Modifier.weight(1f)
                    ) { index ->
                        val folder = ui.galleryFolders[index]
                        ListRow(
                            title = folder.name,
                            subtitle = "${folder.count} 张",
                            selected = index == ui.galleryFolderIndex,
                            titleModifier = Modifier.basicMarquee()
                        )
                    }
                } else {
                    Mono("照片  ${ui.galleryCount} 张", lcdSp(10f), ScreenDim)
                    Spacer(Modifier.height(4.dp))
                    LcdList(
                        itemCount = ui.galleryCount,
                        selectedIndex = ui.galleryIndex,
                        modifier = Modifier.weight(1f)
                    ) { index ->
                        ListRow(
                            title = galleryTitle(ui, index),
                            subtitle = galleryDetail(ui, index),
                            selected = index == ui.galleryIndex,
                            // 文件名常常一长串日期加编号，一行放不下就让它自己滚，
                            // 宽度交给 ListRow 里的 weight(1f) 约束，跑马灯才有边界可滚
                            titleModifier = Modifier.basicMarquee()
                        )
                    }
                }
            }
        }
    }
}

/** 列表与看图页共用的标题 */
internal fun galleryTitle(ui: UiState, index: Int): String =
    ui.galleryItems.getOrNull(index)?.name
        ?: "相机拍摄 ${index - ui.galleryItems.size + 1}"

private fun galleryDetail(ui: UiState, index: Int): String? =
    ui.galleryItems.getOrNull(index)?.detail

/**
 * 看图界面（v1.2.0 重写）。
 *
 * App 内不再自己做缩放与全屏：液晶屏只有几厘米见方，双指手势在这个尺寸上又难对准、
 * 又没有实际收益。现在这里只做两件事：
 * 1. 点图片 / 按确认键 → `ACTION_VIEW` 交给系统图库看大图（那边能缩放、能分享、能识别）；
 * 2. 点标题栏 → 临时把标题栏藏起来 / 再点一下恢复，屏幕小的时候能多让出一行给照片。
 *
 * 全屏缩放那套 `graphicsLayer` + 位移边界全部删掉，连状态字段一起删——
 * 留着不用的手势代码只会让人以为「捏了没反应」。
 */
@Composable
fun GalleryViewScreen(
    ui: UiState,
    onBack: () -> Unit,
    /** 交给系统图库看大图；由 ViewModel 拼 Intent，界面不碰 Context */
    onOpenExternal: () -> Unit
) {
    val count = ui.galleryCount.coerceAtLeast(1)
    val index = ui.galleryIndex.coerceIn(0, count - 1)
    // 标题栏显隐只影响这一屏，不进 UiState：翻页、返回都该恢复成显示
    var showTitle by remember(index) { mutableStateOf(true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val shot = ui.selectedShot
        val photo = ui.galleryImage
        when {
            shot != null -> Image(
                bitmap = shot.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp)
                    .pointerInput(index) { detectTapGestures { onOpenExternal() } },
                contentScale = ContentScale.Fit
            )
            photo != null -> Image(
                bitmap = photo.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp)
                    .pointerInput(index) { detectTapGestures { onOpenExternal() } },
                contentScale = ContentScale.Fit
            )
            ui.galleryLoading -> Text("载入中…", color = Color.White, fontSize = 16.sp)
            else -> Text(
                "这张照片打不开",
                color = Color.White,
                fontSize = 16.sp,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 标题栏：点一下收起，照片能多用一行高度；再点一下回来
        if (showTitle) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable { showTitle = false }
                    .padding(6.dp)
            ) {
                // 标题宽度必须受限，否则 basicMarquee 没有可滚动的边界
                Mono(
                    text = galleryTitle(ui, index),
                    size = lcdSp(10.5f),
                    color = Color.White,
                    weight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee()
                )
                Spacer(Modifier.height(1.dp))
                Mono(
                    "${index + 1}/$count   ${ui.galleryIndex + 1}  点图片看大图 · 点标题隐藏",
                    lcdSp(8.5f),
                    Color.White.copy(alpha = 0.75f)
                )
            }
        } else {
            // 藏起来之后留一个极小的可点区域，不然用户找不到怎么把标题叫回来
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .widthIn(min = 72.dp)
                    .height(18.dp)
                    .clickable { showTitle = true }
            )
        }

        // 屏内返回（右下角）：全屏隐藏标题时也能退出去
        Text(
            text = "返回",
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.55f))
                .border(1.dp, Color.White.copy(alpha = 0.4f))
                .clickable { onBack() }
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
