package com.sage.keyphone.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.DesktopAction
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.AppIcon
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.util.DesktopSlot

/**
 * 桌面（v1.3.4，待机左软键进入）：3×3 九格**应用**快捷方式，默认全空。
 *
 * - 空位按 OK / 数字键 → 进入「挑应用」，选中就放进这一格
 * - 有内容的格按 OK → 打开该应用
 * - 右软键 / 长按 OK / 长按数字键 → 删除格子
 * - 布局锁定时不能删/加
 *
 * 微信扫一扫、付款码那套跨应用入口已移除（打不开且把「添加」搅乱）。
 */
@Composable
fun DesktopScreen(ui: UiState, onDesktopLongPress: (String) -> Unit = {}) {
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("桌面", lcdSp(10.5f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono(
                if (ui.desktopLocked) "布局已锁" else "左软键「操作」· 长按删除",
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
                            val cellSlot = ui.desktopSlots.getOrNull(index)
                            DesktopCell(
                                slot = cellSlot,
                                selected = index == ui.desktopIndex,
                                onTap = { touch.onRowTap(index) },
                                onLongPress = if (cellSlot?.kind == DesktopSlot.KIND_APP) {
                                    { onDesktopLongPress(cellSlot.packageName) }
                                } else null
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 桌面「操作」菜单（v1.4.1）：桌面左软键由「返回」改为「操作」后进入。
 *
 * 条目按当前格子的内容现算（见 [UiState.desktopActions]）：
 * 微信联系人快捷方式多出「视频通话 / 语音通话」；空位是「添加内容」；最后一条永远是「返回待机」，
 * 触摸用户不按红键也能退回待机。OK / 触摸点一行即执行。
 */
@Composable
fun DesktopActionsScreen(ui: UiState) {
    val slot = ui.desktopSlots.getOrNull(ui.desktopIndex)
    val actions = ui.desktopActions
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("桌面 · 操作", lcdSp(10.5f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono(
                "第 ${ui.desktopIndex + 1} 格 · ${slot?.label ?: "空位"}",
                lcdSp(8.5f),
                ScreenDim
            )
        }
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = actions.size,
            selectedIndex = ui.desktopActionIndex.coerceIn(0, (actions.size - 1).coerceAtLeast(0)),
            modifier = Modifier.weight(1f)
        ) { index ->
            val action = actions[index]
            val subtitle = when (action.kind) {
                DesktopAction.KIND_VIDEO, DesktopAction.KIND_VOICE ->
                    if (!ui.accessibilityConnected) {
                        "需先到「设置 → 无障碍服务」开启"
                    } else {
                        "进入聊天后自动点「+ → 视频通话 → 拨通」"
                    }
                DesktopAction.KIND_OPEN -> if (slot == null) "给这一格挑内容" else null
                else -> null
            }
            ListRow(
                title = action.label,
                subtitle = subtitle,
                selected = index == ui.desktopActionIndex
            )
        }
        Mono("桌面空位按 OK / 数字键可主动挑「微信好友」等快捷方式", lcdSp(8f), ScreenDim)
    }
}

@Composable
private fun DesktopCell(
    slot: DesktopSlot?,
    selected: Boolean,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (selected) ScreenInk else Color.Transparent, RoundedCornerShape(7.dp))
            .border(
                1.dp,
                if (selected) ScreenInk else ScreenInk.copy(alpha = 0.22f),
                RoundedCornerShape(7.dp)
            )
            // 触摸：轻点 = 打开/添加（v1.4.0）；长按应用图标 → 该应用自己的快捷方式菜单
            .pointerInput(slot?.packageName, slot?.kind) {
                detectTapGestures(
                    onTap = { onTap?.invoke() },
                    onLongPress = { onLongPress?.invoke() }
                )
            }
            .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (slot == null) {
            Mono(
                "+",
                lcdSp(16f),
                if (selected) ScreenLight.copy(alpha = 0.8f) else ScreenDim.copy(alpha = 0.6f),
                FontWeight.Bold
            )
        } else {
            if (slot.kind == DesktopSlot.KIND_APP) {
                AppIcon(slot.packageName, slot.label, 34.dp)
            } else {
                ShortcutIcon(slot.iconFile, slot.label, 34.dp)
            }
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

/**
 * 应用「添加到桌面」的快捷方式图标：icons 存在 filesDir/shortcut_icons/<iconFile>。
 * 解码放 IO 线程；文件丢了退回首字占位（不空白，用户至少认出是哪一格）。
 */
@Composable
private fun ShortcutIcon(iconFile: String, label: String, size: androidx.compose.ui.unit.Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        iconFile
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (iconFile.isEmpty()) null else runCatching {
                val file = java.io.File(java.io.File(context.filesDir, com.sage.keyphone.util.ShortcutKit.ICON_DIR), iconFile)
                if (!file.exists()) null
                else android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val image = bmp
    if (image != null) {
        androidx.compose.foundation.Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.size(size)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .background(ScreenDim.copy(alpha = 0.18f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            Mono(label.take(1), lcdSp(11f), ScreenDim, FontWeight.Bold)
        }
    }
}

/** 给桌面某一格挑内容：已安装应用 + 系统已有的快捷方式，选中即放入 */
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
                subtitle = if (item.kind == DesktopSlot.KIND_SHORTCUT) {
                    "快捷方式 · ${item.packageName}"
                } else {
                    item.packageName
                },
                selected = index == ui.desktopPickIndex
            )
        }
    }
}

/** 长按应用图标后的快捷方式列表（微信：扫一扫 / 收付款 / 我的二维码） */
@Composable
fun AppShortcutScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono(
                "${ui.shortcutAppLabel} · 快捷方式",
                lcdSp(10.5f),
                ScreenInk,
                FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            // v1.3.5：这里可以「添加」了——左软键把选中的快捷方式放进桌面
            Mono("OK 打开 · 左软键 添加", lcdSp(8f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = ui.appShortcuts.size,
            selectedIndex = ui.appShortcutIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val item = ui.appShortcuts[index]
            ListRow(
                title = item.label,
                subtitle = null,
                selected = index == ui.appShortcutIndex
            )
        }
    }
}
