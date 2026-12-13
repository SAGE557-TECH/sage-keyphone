package com.sage.keyphone.ui.file

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.FILE_CLIP_CUT
import com.sage.keyphone.logic.FILE_MENU_ACTIONS
import com.sage.keyphone.logic.FileEntry
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.MessageBlock
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val fileDateFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

/**
 * 文件管理器（v1.2.0）。
 *
 * 三个软键与方向键的分工：
 * - 左软键「选项」：删除 / 新建文件夹 / 复制 / 粘贴；
 * - 确认键：进入文件夹，或把文件交给系统应用打开；
 * - 右软键 / 左右方向键：回上一级目录（到根目录再退才回主菜单）。
 *
 * 界面只画状态，不做任何文件操作：删除、复制、建目录全在 ViewModel 的 IO 线程里做，
 * 这里连 `java.io.File` 都只用来取路径显示。
 */
@Composable
fun FileManagerScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        // 当前路径：根目录名写大一点，完整路径滚动显示，长路径不会把这一行撑破
        val rootName = File(ui.filePath).name.ifEmpty { ui.filePath }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mono(if (rootName.isEmpty()) "文件管理" else rootName, lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.width(4.dp))
            Mono("${ui.fileEntries.size} 项", lcdSp(9f), ScreenDim)
        }
        Text(
            text = ui.filePath,
            color = ScreenDim,
            fontSize = lcdSp(8.5f),
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 1.dp)
                .basicMarquee()
        )
        Spacer(Modifier.height(3.dp))

        // 没有「所有文件访问」的时候，删除/新建/复制必然失败，先把话说在前面，
        // 否则用户按了半天只得到一句「系统不允许」，会以为是按键坏了
        if (!ui.fileWritable) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Mono("只读", lcdSp(9f), ScreenInk, FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                Mono("设置里开启「所有文件访问」后可改", lcdSp(8.5f), ScreenDim)
            }
        }

        if (ui.fileMenuOpen) {
            FileActionMenu(ui, Modifier.weight(1f))
        } else if (ui.fileEntries.isEmpty()) {
            MessageBlock(
                title = "空文件夹",
                detail = "按左软键「选项」可新建文件夹，右软键回上一级"
            )
        } else {
            LcdList(
                itemCount = ui.fileEntries.size,
                selectedIndex = ui.fileIndex,
                modifier = Modifier.weight(1f)
            ) { index ->
                val entry = ui.fileEntries[index]
                ListRow(
                    title = entry.name,
                    subtitle = fileSubtitle(entry),
                    selected = index == ui.fileIndex,
                    titleModifier = Modifier.basicMarquee()
                )
            }
        }

        // 复制/剪切之后提示一下剪贴板里有东西，否则用户切到目标目录会忘了要粘贴
        if (ui.fileCopiedPath.isNotEmpty() && !ui.fileMenuOpen) {
            Spacer(Modifier.height(2.dp))
            val verb = if (ui.fileClipMode == FILE_CLIP_CUT) "已剪切" else "已复制"
            Mono(
                "$verb：${File(ui.fileCopiedPath).name}（选项→粘贴）",
                lcdSp(8.5f),
                ScreenDim
            )
        }
    }
}

/** 选项菜单：展开时整块盖住列表，光标只在五项里走，右软键收起 */
@Composable
private fun FileActionMenu(ui: UiState, modifier: Modifier = Modifier) {
    val copied = ui.fileCopiedPath.isNotEmpty()
    LcdList(
        itemCount = FILE_MENU_ACTIONS.size,
        selectedIndex = ui.fileMenuIndex,
        modifier = modifier
    ) { index ->
        val label = FILE_MENU_ACTIONS[index]
        ListRow(
            title = label,
            subtitle = when {
                // 「删除」第一次按只是上膛，标题直接写明要再按一次
                index == 0 && ui.fileDeleteArmed -> "再按一次确认删除"
                // 复制和剪切都往剪贴板里放东西，无需前置条件
                index == 1 -> "在当前目录里新建"
                index == 4 && !copied -> "剪贴板是空的"
                else -> null
            },
            selected = index == ui.fileMenuIndex
        )
    }
}

/** 副标题：文件夹写「文件夹」，文件写大小与修改时间 */
private fun fileSubtitle(entry: FileEntry): String = if (entry.isDir) {
    "文件夹"
} else {
    "${fileSize(entry.sizeBytes)}  ${fileDateFormat.format(Date(entry.modifiedMs))}"
}

private fun fileSize(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1fMB", bytes / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.1fGB", bytes / 1024.0 / 1024.0 / 1024.0)
}
