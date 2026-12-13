package com.sage.keyphone.ui.games

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.GAME_ITEMS
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/** 游戏子菜单：两项均分，确认键进入，右软键回主菜单 */
@Composable
fun GamesMenuScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("游戏", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = GAME_ITEMS.size,
            selectedIndex = ui.gameIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            ListRow(
                title = GAME_ITEMS[index],
                subtitle = null,
                selected = index == ui.gameIndex,
                modifier = slot
            )
        }
    }
}
