package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.SceneProfile
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 情景模式。选中项右侧打勾，确认键应用预设；
 * 预设只批量改声音与振动，不锁定用户之后的手动调整。
 */
@Composable
fun ProfileSettingsScreen(ui: UiState) {
    val profiles = SceneProfile.values()
    Column(Modifier.fillMaxSize()) {
        Mono("情景模式", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = profiles.size,
            selectedIndex = ui.profileIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            val profile = profiles[index]
            ValueRow(
                title = if (profile == ui.profile) "● ${profile.label}" else profile.label,
                value = profileSummary(profile),
                selected = index == ui.profileIndex,
                modifier = slot
            )
        }
        Mono("确认键应用", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

/** 把预设的三个开关翻译成人话，省得用户去猜「会议」到底关了什么 */
private fun profileSummary(profile: SceneProfile): String {
    val sound = if (profile.sound) "音开" else "音关"
    val vibrate = if (profile.vibrate) "振开" else "振关"
    val ring = if (profile.maxRing) "·响铃大" else ""
    return "$sound $vibrate$ring"
}
