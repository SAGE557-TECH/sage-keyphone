package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 数据备份（v1.3.8）。
 *
 * 两行：导出数据 / 导入数据。
 * - 导出：弹系统文件保存框，把 联系人 / 笔记 / 通话记录 / 常用联系人 / 桌面 / 常用应用 /
 *   设置项 写成一个 JSON 文件；
 * - 导入：从备份文件恢复，**覆盖**当前这些数据（照片、录音、壁纸图片不在备份内）。
 *
 * 选文件用系统 SAF 选择器（CreateDocument / OpenDocument），不需要存储权限。
 */
@Composable
fun BackupScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("数据备份", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = 2,
            selectedIndex = ui.backupIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            if (index == 0) {
                ValueRow(
                    title = "导出数据",
                    value = "存为文件",
                    selected = ui.backupIndex == 0,
                    modifier = slot
                )
            } else {
                ValueRow(
                    title = "导入数据",
                    value = "覆盖当前",
                    selected = ui.backupIndex == 1,
                    modifier = slot
                )
            }
        }
        // 一行说明，避免用户以为照片/录音也在备份里
        Mono("含联系人·笔记·通话·桌面·设置，不含图片", lcdSp(8.5f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}
