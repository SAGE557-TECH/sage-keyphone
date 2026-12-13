package com.sage.keyphone.ui.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.ABOUT_ROW_COUNT
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 关于应用。前五项是从 Build / PackageManager 读出来的真实值，
 * 后两项是可执行动作：看许可摘要、恢复出厂（连按两次才生效）。
 * 数值都在进入界面时读好放进 UiState，这里只做渲染。
 */
@Composable
fun AboutScreen(ui: UiState) {
    if (ui.aboutLegal) {
        LegalContent()
        return
    }
    val info = ui.deviceInfo
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("SAGE 按键机", lcdSp(11f), ScreenInk, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Mono("v${info.versionName}", lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = ABOUT_ROW_COUNT,
            selectedIndex = ui.aboutIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            val selected = index == ui.aboutIndex
            when (index) {
                0 -> ValueRow(
                    "软件版本",
                    "v${info.versionName} (Build ${info.versionCode})",
                    selected,
                    modifier = slot
                )
                1 -> ValueRow("设备型号", info.model, selected, modifier = slot)
                2 -> ValueRow("Android", info.androidVersion, selected, modifier = slot)
                3 -> ValueRow("处理器", info.abi, selected, modifier = slot)
                4 -> ValueRow(
                    "屏幕",
                    "${info.screenPx} px",
                    selected,
                    modifier = slot
                )
                5 -> ValueRow("法律信息", "查看", selected, modifier = slot)
                else -> ValueRow(
                    "恢复出厂",
                    if (ui.factoryArmed) "再按确认" else "模拟清空",
                    selected,
                    modifier = slot,
                    muted = !ui.factoryArmed
                )
            }
        }
        Mono("屏幕 ${info.screenDp} dp  数据均取自本机", lcdSp(8f), ScreenDim)
    }
}

/** 法律信息：纯文本页，任意键返回由 ViewModel 统一处理 */
@Composable
private fun LegalContent() {
    Column(Modifier.fillMaxSize()) {
        Mono("法律信息", lcdSp(12f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Mono("SAGE 按键机 为键盘机交互演示应用", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        Mono("依赖：AndroidX、Compose、Room、CameraX、Coil、pinyin4j", lcdSp(8f), ScreenDim)
        Mono("许可：Apache License 2.0 / pinyin4j MPL 1.1", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        Mono("不采集、不上传任何个人数据", lcdSp(9f), ScreenDim)
        Mono("通讯录与通话记录仅在本机读写", lcdSp(9f), ScreenDim)
        Mono("权限只用于通讯录、拨号、媒体与录音", lcdSp(9f), ScreenDim)
    }
}
