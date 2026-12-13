package com.sage.keyphone.ui.media

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 图库 / 音乐 / 视频共用的「还没授权」提示。
 * 三个界面的权限是同一组，文案也统一，避免同一个问题在三处说三种话。
 */
@Composable
internal fun MediaPermissionHint() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        Mono("需照片与媒体权限", lcdSp(13f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Mono("左软键「允许」会弹出系统授权框", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(3.dp))
        Mono("若已拒绝过，请到系统设置里手动开启", lcdSp(9f), ScreenDim)
        Spacer(Modifier.weight(1f))
    }
}

/** 媒体库里这一类是空的；和后缀文案无关，三处共用一句 */
@Composable
internal fun MediaEmptyHint(title: String, detail: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        Mono(title, lcdSp(13f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Mono(detail, lcdSp(9f), ScreenDim)
        Spacer(Modifier.weight(1f))
    }
}
