package com.sage.keyphone.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.SEARCH_ENGINES
import com.sage.keyphone.logic.UiState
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
import top.yukonga.miuix.kmp.basic.TextField

/**
 * SAGE 搜索 Lite（v1.4.0）——「浏览器」其实不打开网页，只做搜索跳转。
 *
 * 逻辑照搬 lite.html：选引擎 → 输关键词 → 拼出对应引擎的搜索地址交给系统浏览器，
 * 不中转、不内嵌 WebView。引擎表与参数名见 [SEARCH_ENGINES]。
 *
 * 操作：
 * - 触摸：点引擎行选引擎、点输入框打字、点「搜索」按钮直接搜
 * - 按键：上下在「引擎 / 输入框 / 搜索」三行间移动，左右在搜索页直接换引擎，
 *   OK 在引擎行打开引擎列表、在输入框 / 按钮上执行搜索；数字键照常用 T9 打字
 *
 * 界面用 MIUIx 的 Card / TextField / Button 搭（模式与 HyperOS 一致），
 * 颜色走 SageMiuixTheme 映射过的液晶屏配色，和周围文字不打架。
 */
@Composable
fun SearchScreen(ui: UiState, onQueryChange: (String) -> Unit) {
    val touch = LocalDisplayTouch.current
    val engine = ui.currentSearchEngine
    // MIUIx TextField 要 TextFieldValue 才能自己管光标；外部（T9 键）改了文本就同步过来
    var field by remember { mutableStateOf(TextFieldValue(ui.searchQuery, TextRange(ui.searchQuery.length))) }
    LaunchedEffect(ui.searchQuery) {
        if (field.text != ui.searchQuery) {
            field = TextFieldValue(ui.searchQuery, TextRange(ui.searchQuery.length))
        }
    }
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
            // 第 1 行：关键词输入框（MIUIx TextField）。点它聚焦并弹出系统键盘；
            // 下方实体键盘的数字键也能通过 T9 输入
            TextField(
                value = field,
                onValueChange = {
                    field = it
                    if (it.text != ui.searchQuery) onQueryChange(it.text)
                },
                modifier = Modifier.fillMaxWidth(),
                insideMargin = DpSize(10.dp, 6.dp),
                cornerRadius = 10.dp,
                label = "输入关键词",
                singleLine = true
            )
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
        // T9 拼音输入时的候选栏（按 1 选字）
        if (ui.pinyinDigits.isNotEmpty() || !ui.pinyinMode) {
            PinyinBar(ui)
        } else {
            Spacer(Modifier.height(2.dp))
        }
        Mono(
            "结果直接跳到 ${engine.label}，不中转",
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
