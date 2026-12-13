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
import com.sage.keyphone.ui.HairLine
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk

/**
 * 计算器：第一行表达式，第二行当前输入或结果。
 * 显示区右对齐，长数字逐级缩字号，风格贴近真实计算器。
 */
@Composable
fun CalculatorScreen(ui: UiState) {
    val calc = ui.calculator
    val display = calc.display.ifEmpty { "0" }
    val size = when {
        display.length > 11 -> lcdSp(17f)
        display.length > 8 -> lcdSp(21f)
        else -> lcdSp(30f)
    }
    Column(Modifier.fillMaxSize()) {
        Mono(
            text = calc.expression.ifEmpty { "计算器" },
            lcdSp(11f),
            ScreenDim
        )
        Spacer(Modifier.height(3.dp))
        HairLine()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.CenterEnd
        ) {
            Mono(
                text = display,
                size = size,
                color = ScreenInk,
                weight = FontWeight.Bold,
                align = TextAlign.End
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Mono(
                text = if (calc.pendingOperator == null) "数字输入" else "待运算 ${calc.pendingOperator}",
                lcdSp(8f),
                ScreenDim
            )
            Mono("# 小数点   * 换运算符", lcdSp(8f), ScreenDim)
        }
    }
}
