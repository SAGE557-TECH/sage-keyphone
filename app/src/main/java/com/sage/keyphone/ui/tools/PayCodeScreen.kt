package com.sage.keyphone.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.MessageBlock
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 付款码（v1.3.4 二轮）：用户自己上传的图片，全屏显示给别人扫。
 *
 * 不做微信内部页面跳转——用户确认「肯定打不开」，而且他也不想折腾了：
 * 存一张自己微信付款码的截图，点右软键就展示出来，扫码枪照样认。
 * 背景纯白：付款码是白底黑条，纯色背景最容易识别。
 */
@Composable
fun PayCodeScreen(ui: UiState) {
    if (ui.payCodeUri.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Mono("付款码", lcdSp(10.5f), ScreenInk, FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Mono("对着扫码器", lcdSp(8f), ScreenDim)
            }
            MessageBlock(
                title = "还没有付款码",
                detail = "按 OK 选一张自己的微信付款码图片"
            )
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("付款码", lcdSp(10.5f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("对着扫码器 · OK 重选", lcdSp(8f), ScreenDim)
        }
        Spacer(Modifier.height(2.dp))
        coil.compose.AsyncImage(
            model = ui.payCodeUri,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentScale = ContentScale.Fit
        )
    }
}
