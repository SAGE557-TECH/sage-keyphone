package com.sage.keyphone.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.MORE_APPS
import com.sage.keyphone.logic.MoreApp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ScrollingText
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 主菜单「更多应用」：几个我们自己维护的外部工具入口。
 *
 * 和「我的应用」的区别要说清——那个列的是本机装了的 App，这个是我们自己的网页 / 网盘，
 * 按下去用浏览器打开。图标是自绘的 VectorDrawable，不依赖任何图标包。
 */
@Composable
fun MoreAppsScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("更多应用", lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.width(4.dp))
            Mono("${ui.moreAppIndex + 1}/${MORE_APPS.size}", lcdSp(9f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono("浏览器打开", lcdSp(8.5f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))

        LcdList(
            itemCount = MORE_APPS.size,
            selectedIndex = ui.moreAppIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            MoreAppRow(MORE_APPS[index], index == ui.moreAppIndex)
        }

        Mono(
            "这些都是网页 / 网盘入口，不是本机已安装的应用",
            lcdSp(8.5f),
            ScreenDim
        )
    }
}

@Composable
private fun MoreAppRow(app: MoreApp, selected: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) ScreenInk else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(app.iconRes),
            contentDescription = null,
            tint = if (selected) ScreenLight else ScreenInk,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f)) {
            ScrollingText(
                text = app.name,
                size = lcdSp(12f),
                color = if (selected) ScreenLight else ScreenInk,
                weight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
            Mono(
                text = if (app.password.isEmpty()) app.detail else "${app.detail} · 提取码 ${app.password}",
                size = lcdSp(8.5f),
                color = if (selected) ScreenLight.copy(alpha = 0.8f) else ScreenDim
            )
        }
    }
}
