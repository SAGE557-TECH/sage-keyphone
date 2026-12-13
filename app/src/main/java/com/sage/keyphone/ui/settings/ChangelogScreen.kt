package com.sage.keyphone.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.Changelog
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 更新日志（v1.1.0 新增）。
 *
 * 内容来自 [Changelog]，不在界面里解析 markdown：
 * 单色小屏上 `#`、`**`、`-` 这些符号比正文还显眼，读起来更费劲。
 * 这里按「版本标题（加粗大字）+ 要点（小字）」排版，上下键逐行滚动，选中行反色。
 */
@Composable
fun ChangelogScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("更新日志  ${Changelog.currentVersion}", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = Changelog.rows.size,
            selectedIndex = ui.changelogIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val row = Changelog.rows[index]
            val selected = index == ui.changelogIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (selected) ScreenInk else Color.Transparent)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.Top
            ) {
                Mono(
                    text = if (row.isHeader) "■" else "·",
                    lcdSp(if (row.isHeader) 10f else 9f),
                    if (selected) ScreenLight else ScreenDim
                )
                Spacer(Modifier.width(4.dp))
                Mono(
                    text = row.text,
                    lcdSp(if (row.isHeader) 12f else 10.5f),
                    if (selected) ScreenLight else ScreenInk,
                    if (row.isHeader) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
        Mono("上下键滚动，红键返回", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}
