package com.sage.keyphone.ui.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.TETRIS_COLS
import com.sage.keyphone.logic.TETRIS_ROWS
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.logic.pieceCells
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 俄罗斯方块：场地按 10:16 的比例贴合可用区域，格宽取宽高两个方向的较小值，
 * 所以竖屏窄、横屏宽都不会拉伸格子。顶部显示分数与「下一个」，底部是按键说明。
 */
@Composable
fun TetrisScreen(ui: UiState) {
    val state = ui.tetris
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("俄罗斯方块", lcdSp(10f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("分数 ${state.score}", lcdSp(10f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Mono("行 ${state.lines}", lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val cellWidth = maxWidth / TETRIS_COLS
            val cellHeight = maxHeight / TETRIS_ROWS
            val cell = if (cellWidth < cellHeight) cellWidth else cellHeight
            Canvas(
                modifier = Modifier
                    .size(cell * TETRIS_COLS, cell * TETRIS_ROWS)
                    .border(1.dp, ScreenInk)
            ) {
                val unit = size.width / TETRIS_COLS
                val gridColor = ScreenInk.copy(alpha = 0.12f)
                for (col in 0..TETRIS_COLS) {
                    drawLine(gridColor, Offset(col * unit, 0f), Offset(col * unit, size.height), 1f)
                }
                for (row in 0..TETRIS_ROWS) {
                    drawLine(gridColor, Offset(0f, row * unit), Offset(size.width, row * unit), 1f)
                }
                // 已固定的方块：按种类给不同灰度，堆叠层次看得清
                for (row in 0 until TETRIS_ROWS) {
                    for (col in 0 until TETRIS_COLS) {
                        val value = state.board[row][col]
                        if (value == 0) continue
                        drawRect(
                            color = ScreenInk.copy(alpha = cellAlpha(value)),
                            topLeft = Offset(col * unit + unit * 0.06f, row * unit + unit * 0.06f),
                            size = Size(unit * 0.88f, unit * 0.88f)
                        )
                    }
                }
                // 当前下落的方块：最实的一层，和已固定的区分开
                for (cellOffset in pieceCells(state.piece, state.rotation)) {
                    val col = state.pieceX + cellOffset.x
                    val row = state.pieceY + cellOffset.y
                    if (row < 0 || row >= TETRIS_ROWS) continue
                    drawRect(
                        color = ScreenInk,
                        topLeft = Offset(col * unit + unit * 0.04f, row * unit + unit * 0.04f),
                        size = Size(unit * 0.92f, unit * 0.92f)
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("下一个", lcdSp(9f), ScreenDim)
            Spacer(Modifier.width(4.dp))
            NextPiecePreview(piece = state.next)
            Spacer(Modifier.weight(1f))
            val tip = if (state.gameOver) "结束 得分 ${state.score}" else "◀▶移动 确认旋转 上硬降"
            Mono(tip, lcdSp(9f), ScreenDim)
        }
    }
}

/** 已固定格子的灰度：不同值错开，避免整块糊成一片 */
private fun cellAlpha(value: Int): Float = 0.45f + 0.08f * (value % 5)

/** 「下一个」预览：4×4 的小画布，用同一套 pieceCells 取格点 */
@Composable
private fun NextPiecePreview(piece: Int) {
    Canvas(Modifier.size(22.dp).border(1.dp, ScreenDim)) {
        val unit = size.width / 4f
        for (cellOffset in pieceCells(piece, 0)) {
            drawRect(
                color = ScreenInk,
                topLeft = Offset(cellOffset.x * unit + unit * 0.08f, cellOffset.y * unit + unit * 0.08f),
                size = Size(unit * 0.84f, unit * 0.84f)
            )
        }
    }
}
