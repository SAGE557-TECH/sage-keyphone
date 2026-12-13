package com.sage.keyphone.ui.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.SNAKE_GRID
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 贪吃蛇：Canvas 按实际可用边长画一个正方形网格，格宽由边长除出来，
 * 因此屏幕高矮只会改变格子大小，不会让画面变形。
 */
@Composable
fun SnakeScreen(ui: UiState) {
    val state = ui.snake
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("贪吃蛇", lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("分数 ${state.score}", lcdSp(11f), ScreenInk, FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val side = if (maxWidth < maxHeight) maxWidth else maxHeight
            Canvas(
                modifier = Modifier
                    .size(side)
                    .border(1.dp, ScreenInk)
            ) {
                val cell = size.minDimension / SNAKE_GRID
                val gridColor = ScreenInk.copy(alpha = 0.12f)
                for (index in 0..SNAKE_GRID) {
                    val pos = index * cell
                    drawLine(gridColor, Offset(pos, 0f), Offset(pos, size.height), 1f)
                    drawLine(gridColor, Offset(0f, pos), Offset(size.width, pos), 1f)
                }
                // 蛇身：格内留一点缝，逐节看得清
                state.body.forEachIndexed { index, segment ->
                    drawRect(
                        color = ScreenInk.copy(alpha = if (index == 0) 1f else 0.78f),
                        topLeft = Offset(segment.x * cell + cell * 0.06f, segment.y * cell + cell * 0.06f),
                        size = Size(cell * 0.88f, cell * 0.88f)
                    )
                }
                // 食物画成实心圆，与方块状的蛇身区分
                if (state.food.x >= 0 && state.food.y >= 0) {
                    drawCircle(
                        color = ScreenInk,
                        radius = cell * 0.3f,
                        center = Offset(
                            state.food.x * cell + cell / 2f,
                            state.food.y * cell + cell / 2f
                        )
                    )
                }
                // 结束后叠一层叉号提示，不挡住分数文字
                if (state.gameOver) {
                    drawRect(color = ScreenInk.copy(alpha = 0.08f))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        val status = when {
            state.gameOver -> "游戏结束  得分 ${state.score}  左软键重开"
            ui.snakeReady -> "确认键或方向键开始"
            ui.snakePaused -> "已暂停  确认键继续"
            else -> "方向键转向  确认键暂停"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Mono(status, lcdSp(9f), ScreenDim)
        }
    }
}
