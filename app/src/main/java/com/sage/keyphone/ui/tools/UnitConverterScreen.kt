package com.sage.keyphone.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.logic.UnitConverter
import com.sage.keyphone.ui.HairLine
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk

/**
 * 单位换算：上下切类别、左右切单位对、数字键输入数值，结果实时显示并保留两位小数。
 */
@Composable
fun UnitConverterScreen(ui: UiState) {
    val category = ui.converterCategory
    val pair = ui.converterPair
    val label = UnitConverter.pairLabel(category, pair)
    val input = ui.converterInput.ifEmpty { "0" }
    // 修：输入为空时上面显示的是「0」，结果却按空串解析成 null 显示「—」，自相矛盾。
    // 统一用展示值（空=0）参与换算：空输入 → 0 → 0.00
    val value = input.toDoubleOrNull()
    val result = if (value == null) {
        "—"
    } else {
        UnitConverter.formatResult(UnitConverter.convert(category, pair, value))
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mono(UnitConverter.categoryLabel(category), lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("${category + 1}/${UnitConverter.categories.size}", lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(2.dp))
        Mono(label, lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(3.dp))
        HairLine()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.CenterEnd
        ) {
            Column(horizontalAlignment = Alignment.End) {
                Mono(input, lcdSp(24f), ScreenInk, FontWeight.Bold, align = TextAlign.End)
                Spacer(Modifier.height(4.dp))
                Mono("= $result", lcdSp(16f), ScreenInk, align = TextAlign.End)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Mono("上下 换类别", lcdSp(8f), ScreenDim)
            Mono("左右 换单位", lcdSp(8f), ScreenDim)
        }
    }
}
