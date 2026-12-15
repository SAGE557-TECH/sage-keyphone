package com.sage.keyphone.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.AppIcon
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.util.DesktopSlot
import com.sage.keyphone.util.DesktopStore

/**
 * 桌面（v1.3.4，待机左软键进入）：3×3 九格快捷方式，默认全空。
 *
 * - 数字键 1~9 = 九格的直达键：有内容直接打开，空位进去挑内容
 * - 软键固定：左返回、中扫一扫、右付款码（微信两个内部 Activity）
 * - 长按数字键删除对应格子；布局锁定时不能删/加
 */
@Composable
fun DesktopScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("桌面", lcdSp(10.5f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono(
                if (ui.desktopLocked) "布局已锁" else "长按 OK 扫一扫 · 右键付款码",
                lcdSp(8f),
                ScreenDim
            )
        }
        Spacer(Modifier.height(3.dp))
        Column(Modifier.weight(1f)) {
            for (row in 0 until 3) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (col in 0 until 3) {
                        val index = row * 3 + col
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(3.dp)
                        ) {
                            DesktopCell(
                                slot = ui.desktopSlots.getOrNull(index),
                                selected = index == ui.desktopIndex
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopCell(slot: DesktopSlot?, selected: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (selected) ScreenInk else Color.Transparent, RoundedCornerShape(7.dp))
            .border(
                1.dp,
                if (selected) ScreenInk else ScreenInk.copy(alpha = 0.22f),
                RoundedCornerShape(7.dp)
            )
            .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when {
            slot == null -> Mono(
                "+",
                lcdSp(16f),
                if (selected) ScreenLight.copy(alpha = 0.8f) else ScreenDim.copy(alpha = 0.6f),
                FontWeight.Bold
            )
            slot.kind == DesktopSlot.KIND_APP -> AppIcon(slot.value, slot.label, 34.dp)
            else -> Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(
                        if (slot.kind == DesktopSlot.KIND_WX_SCAN) Color(0xFF2E8B57) else Color(0xFF3F7A4B),
                        RoundedCornerShape(7.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Mono(
                    if (slot.kind == DesktopSlot.KIND_WX_SCAN) "扫" else "付",
                    lcdSp(11f),
                    Color.White,
                    FontWeight.Bold
                )
            }
        }
        if (slot != null) {
            Spacer(Modifier.height(4.dp))
            Mono(
                slot.label,
                lcdSp(10f),
                if (selected) ScreenLight else ScreenInk,
                FontWeight.Bold
            )
        }
    }
}

/** 给桌面某一格挑内容：微信扫一扫 / 付款码 在最前，后面是已安装应用 */
@Composable
fun DesktopPickScreen(ui: UiState) {
    val candidates = ui.desktopPickCandidates
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono(
                "给第 ${ui.desktopPickSlot + 1} 格挑内容",
                lcdSp(10.5f),
                ScreenInk,
                FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Mono("${candidates.size} 项", lcdSp(8f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = candidates.size,
            selectedIndex = ui.desktopPickIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val item = candidates[index]
            ListRow(
                title = item.label,
                subtitle = when (item.kind) {
                    DesktopSlot.KIND_WX_SCAN -> "微信扫一扫"
                    DesktopSlot.KIND_WX_PAY -> "自己的付款码图（从相册选）"
                    else -> item.value
                },
                selected = index == ui.desktopPickIndex
            )
        }
    }
}
