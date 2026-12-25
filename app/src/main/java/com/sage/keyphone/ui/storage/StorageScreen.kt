package com.sage.keyphone.ui.storage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.ActionRow
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import java.util.Locale

/**
 * 存储管理。数据来自 StatFs 与 App 自己的目录，都是真实值：
 * 总量/可用量是整块 data 分区，安装包取 sourceDir 的文件大小，App 数据是
 * cacheDir + filesDir 的实际占用；「清理缓存」会真的删除 cacheDir 里的内容。
 */
@Composable
fun StorageScreen(ui: UiState) {
    val storage = ui.storage
    val ready = storage.totalBytes > 0L
    val touch = LocalDisplayTouch.current
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("存储", lcdSp(11f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono(
                text = if (ready) {
                    "已用 ${formatSize(storage.usedBytes)} / ${formatSize(storage.totalBytes)}"
                } else {
                    "读取中"
                },
                size = lcdSp(9f),
                color = ScreenDim
            )
        }
        Spacer(Modifier.height(3.dp))
        UsageBar(usedRatio = if (ready) storage.usedBytes.toFloat() / storage.totalBytes else 0f)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = 5,
            selectedIndex = ui.storageIndex.coerceAtMost(4),
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            val selected = index == ui.storageIndex
            // 数据还没读完时不要显示 0 B / 0.0 GB，那看起来像「磁盘空了」；统一显示省略号
            val pending = "…"
            when (index) {
                0 -> ValueRow("总容量", if (ready) formatSize(storage.totalBytes) else pending, selected, modifier = slot)
                1 -> ValueRow("可用", if (ready) formatSize(storage.availableBytes) else pending, selected, modifier = slot)
                2 -> ValueRow("已用", if (ready) formatSize(storage.usedBytes) else pending, selected, modifier = slot)
                3 -> ValueRow("安装包", formatSize(storage.apkBytes), selected, modifier = slot)
                else -> ValueRow(
                    "App 数据",
                    "${formatSize(storage.dataBytes)}  缓存 ${formatSize(storage.cacheBytes)}",
                    selected,
                    modifier = slot
                )
            }
        }
        ActionRow("清空通话记录", focused = ui.storageIndex == 5, onClick = { touch.onRowTap(5) })
        ActionRow("清理缓存", focused = ui.storageIndex == 6, onClick = { touch.onRowTap(6) })
    }
}

/** 已用/可用比例条：一条底槽加一段已用，不画饼图，小屏上更清楚 */
@Composable
private fun UsageBar(usedRatio: Float) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
    ) {
        val radius = CornerRadius(3.dp.toPx())
        drawRoundRect(
            color = ScreenInk.copy(alpha = 0.15f),
            size = size,
            cornerRadius = radius
        )
        val usedWidth = size.width * usedRatio.coerceIn(0f, 1f)
        if (usedWidth > 0f) {
            drawRoundRect(
                color = ScreenInk.copy(alpha = 0.85f),
                topLeft = Offset(0f, 0f),
                size = Size(usedWidth, size.height),
                cornerRadius = radius
            )
        }
    }
}

/** 字节数格式化：超过 1GB 用 GB，否则 MB，再小用 KB */
private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L ->
        String.format(Locale.US, "%.2f GB", bytes / 1073741824f)
    bytes >= 1024L * 1024L ->
        String.format(Locale.US, "%.1f MB", bytes / 1048576f)
    bytes >= 1024L ->
        String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> "$bytes B"
}
