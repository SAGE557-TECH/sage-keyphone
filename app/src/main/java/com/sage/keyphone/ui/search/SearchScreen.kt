package com.sage.keyphone.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.SEARCH_ENGINES
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdInput
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.PinyinBar
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card

/**
 * SAGE 搜索 Lite（v1.4.0）——「浏览器」其实不打开网页，只做搜索跳转。
 *
 * 逻辑照搬 lite.html：选引擎 → 输关键词 → 拼出对应引擎的搜索地址交给系统浏览器，
 * 不中转、不内嵌 WebView。引擎表与参数名见 [SEARCH_ENGINES]。
 *
 * v1.4.1 按键冲突修复：
 * - 关键词框换回 [LcdInput]（原先用 MIUIx TextField 的浮动 label，输入字和「输入关键词」
 *   两个字叠在同一块区域里，看起来像两层文字糊在一起）；标签单独放在行首，输入框里
 *   空着才显示占位提示。
 * - 正在 T9 拼字（有拼音缓冲）时，左右键挪候选光标、上下键翻候选页；
 *   没在拼字时，上下键在「引擎 / 关键词 / 搜索」三行之间移动，左右键直接换引擎。
 *
 * 触摸：点引擎行或搜索按钮走 onRowTap；点关键词框由 [LcdInput] 自己聚焦并弹出系统键盘。
 */
@Composable
fun SearchScreen(ui: UiState, onQueryChange: (String) -> Unit) {
    val touch = LocalDisplayTouch.current
    val engine = ui.currentSearchEngine
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("SAGE 搜索", lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("Lite · ${SEARCH_ENGINES.size} 个引擎", lcdSp(8f), ScreenDim)
        }
        Spacer(Modifier.height(4.dp))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            cornerRadius = 12.dp,
            insideMargin = DpSize(10.dp, 8.dp),
            color = ScreenInk.copy(alpha = 0.05f)
        ) {
            // 第 0 行：当前引擎。点它或按 OK → 打开引擎列表
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(engine.key) {
                        detectTapGestures(onTap = { touch.onRowTap(0) })
                    }
                    .background(
                        if (ui.searchRow == 0) ScreenInk else Color.Transparent,
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Mono(
                    "搜索引擎",
                    lcdSp(10f),
                    if (ui.searchRow == 0) ScreenLight.copy(alpha = 0.8f) else ScreenDim
                )
                Spacer(Modifier.weight(1f))
                Mono(
                    "${engine.label} ▾",
                    lcdSp(10.5f),
                    if (ui.searchRow == 0) ScreenLight else ScreenInk,
                    FontWeight.Bold
                )
            }
            Spacer(Modifier.height(6.dp))
            // 第 1 行：关键词输入。标签独立在行首，输入框只有正文 / 占位提示，不再叠字
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Mono(
                    "关键词",
                    lcdSp(9.5f),
                    if (ui.searchRow == 1) ScreenInk else ScreenDim,
                    FontWeight.Bold
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            if (ui.searchRow == 1) ScreenLight.copy(alpha = 0.92f)
                            else ScreenInk.copy(alpha = 0.04f),
                            RoundedCornerShape(8.dp)
                        )
                        .border(
                            1.2.dp,
                            if (ui.searchRow == 1) ScreenInk else ScreenInk.copy(alpha = 0.25f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    LcdInput(
                        value = ui.searchQuery,
                        onValueChange = onQueryChange,
                        placeholder = "2-9 拼音或点这里打字",
                        fontSize = lcdSp(11f),
                        active = ui.searchRow == 1,
                        bold = ui.searchRow == 1
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            // 第 2 行：搜索按钮（MIUIx Button，submit 样式 = 主按钮）
            Button(
                text = "搜索",
                onClick = { touch.onRowTap(2) },
                submit = true,
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 10.dp,
                minHeight = 34.dp
            )
        }
        // T9 拼音候选栏：停在输入行、正在拼字或切到字母模式时显示
        if (ui.searchRow == 1 || ui.pinyinDigits.isNotEmpty() || !ui.pinyinMode) {
            PinyinBar(ui)
        } else {
            Spacer(Modifier.height(2.dp))
        }
        Mono(
            if (ui.pinyinDigits.isNotEmpty()) {
                "左右换字 · 上下翻页 · 1 选字"
            } else if (ui.searchRow == 1) {
                "2-9 拼音 · 上下换行 · 左右换引擎"
            } else {
                "上下换行 · 左右换引擎 · 点关键词可打字"
            },
            lcdSp(8f),
            ScreenDim,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 搜索引擎列表：7 个引擎单选，当前引擎打勾；触摸点一行 / OK 选用 */
@Composable
fun SearchEnginesScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("搜索引擎", lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("${SEARCH_ENGINES.size} 个", lcdSp(8.5f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = SEARCH_ENGINES.size,
            selectedIndex = ui.searchEngineIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val engine = SEARCH_ENGINES[index]
            val current = engine.key == ui.searchEngineKey
            ListRow(
                title = if (current) "✓ ${engine.label}" else engine.label,
                subtitle = if (engine.key == "google" || engine.key == "duckduckgo") {
                    "中国大陆无法访问"
                } else {
                    null
                },
                selected = index == ui.searchEngineIndex
            )
        }
    }
}
