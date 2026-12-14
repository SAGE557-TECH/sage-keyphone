package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.MessageBlock
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.util.QuickContacts

/**
 * 常用联系人设置（v1.3.2）。
 *
 * 九个位对应待机界面的 1~9。绑好之后老人在待机按一下数字就看到是谁，
 * 再按绿键拨出——不用长按、不用进通讯录翻。
 * 中键挑人，左软键（选项）清掉这一位。
 */
@Composable
fun QuickContactsScreen(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("常用联系人", lcdSp(10.5f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("最多 ${QuickContacts.SLOTS} 个", lcdSp(8.5f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = QuickContacts.SLOTS,
            selectedIndex = ui.quickSettingIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val slot = index + 1
            val bound = ui.quickContacts.firstOrNull { it.slot == slot }
            ListRow(
                title = if (bound == null) "$slot   未设置" else "$slot   ${bound.name}",
                subtitle = bound?.number,
                selected = index == ui.quickSettingIndex
            )
        }
    }
}

/**
 * 给某个位挑联系人。
 *
 * 列表就是通讯录本身，数字键可以做 T9 搜索，和通讯录页的手感一致；
 * 挑中后直接回到上一页并停在刚设好的那一行，用户能立刻看到结果。
 */
@Composable
fun QuickContactPickScreen(ui: UiState) {
    val candidates = ui.quickPickCandidates
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono(
                text = "给 ${ui.quickPickSlot} 号选人",
                size = lcdSp(10.5f),
                color = ScreenInk,
                weight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Mono(
                text = if (ui.quickQuery.isEmpty()) "按数字搜索" else "搜 ${ui.quickQuery}",
                size = lcdSp(8.5f),
                color = ScreenDim
            )
        }
        Spacer(Modifier.height(3.dp))
        if (candidates.isEmpty()) {
            MessageBlock(
                title = "没有联系人",
                detail = if (ui.contacts.isEmpty()) "通讯录是空的" else "换个数字试试"
            )
        } else {
            LcdList(
                itemCount = candidates.size,
                selectedIndex = ui.contactIndex,
                modifier = Modifier.weight(1f)
            ) { index ->
                val contact = candidates[index]
                ListRow(
                    title = contact.name,
                    subtitle = contact.number,
                    selected = index == ui.contactIndex
                )
            }
        }
        Mono("OK 绑定 · 返回 取消", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}
