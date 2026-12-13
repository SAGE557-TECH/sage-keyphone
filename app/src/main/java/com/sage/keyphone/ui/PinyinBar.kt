package com.sage.keyphone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.LocalUiScale
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 拼音候选栏。信息与记事本共用，只显示状态，不产生任何按键回显。
 *
 * 一行六个候选字，光标所在的那个反色显示；翻页与挪光标全部由方向键完成，
 * 1 键选字。没有候选时这一行改成操作提示，高度基本不变，正文不会跳。
 */
@Composable
internal fun PinyinBar(ui: UiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            !ui.pinyinMode -> Hint("字母输入  按 * 回到拼音")
            ui.pinyinDigits.isEmpty() -> Hint("2-9 拼音  ←→ 换字  ↑↓ 换音节  1 选字")
            ui.candidates.isEmpty() -> Hint("${ui.pinyinDigits} 无候选  右软键退一位")
            else -> {
                val page = ui.visibleCandidates
                // 候选格宽度跟缩放档走：固定宽度让六个字靠左聚成一行，
                // 用等分权重会把两个字也摊到整个屏宽，看起来像表格
                val cellWidth = (16f * LocalUiScale.current.lcd).dp
                for (index in 0 until page.size) {
                    CandidateCell(
                        text = page[index],
                        selected = index == ui.candidateCursor,
                        modifier = Modifier.width(cellWidth)
                    )
                }
                Spacer(Modifier.weight(1f))
                if (ui.candidatePageCount > 1) {
                    Mono(
                        text = "${ui.candidatePage + 1}/${ui.candidatePageCount}",
                        size = lcdSp(8f),
                        color = ScreenDim
                    )
                }
            }
        }
    }
}

@Composable
private fun CandidateCell(text: String, selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.padding(horizontal = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) ScreenLight else ScreenInk,
            fontSize = lcdSp(13f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = if (selected) ScreenInk else Color.Transparent,
                    shape = RoundedCornerShape(3.dp)
                )
                .padding(vertical = 1.dp)
        )
    }
}

@Composable
private fun Hint(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Mono(text, lcdSp(8.5f), ScreenDim)
    }
}
