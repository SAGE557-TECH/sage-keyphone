package com.sage.keyphone.ui.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.TOOL_ITEMS
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.theme.ScreenDim

/** 工具子菜单：七项竖排，超出可视区由 LcdList 滚动 */
@Composable
fun ToolsMenuScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("工具", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = TOOL_ITEMS.size,
            selectedIndex = ui.toolIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            ListRow(
                title = TOOL_ITEMS[index],
                subtitle = null,
                selected = index == ui.toolIndex,
                modifier = slot
            )
        }
    }
}
