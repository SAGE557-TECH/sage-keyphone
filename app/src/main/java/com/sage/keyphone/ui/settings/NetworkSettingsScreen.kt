package com.sage.keyphone.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.ActionRow
import com.sage.keyphone.ui.LocalDisplayTouch
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 网络与连接：全部读系统真实状态（ConnectivityManager / BluetoothManager），
 * 普通应用没有开关 Wi-Fi、蓝牙的权限，所以只展示 + 跳系统设置，不再做假开关。
 *
 * 直接拨号放在这里，是因为它决定绿键走 ACTION_CALL 还是 ACTION_DIAL，
 * 属于「通话通道」的取用方式，与网络页其余项同属连接配置。
 */
@Composable
fun NetworkSettingsScreen(ui: UiState) {
    val touch = LocalDisplayTouch.current
    val network = ui.network
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("网络与连接", lcdSp(11f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono("系统实时状态", lcdSp(8f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        EvenList(
            itemCount = 4,
            selectedIndex = ui.networkIndex.coerceAtMost(3),
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            val selected = index == ui.networkIndex
            when (index) {
                0 -> ValueRow(
                    title = "Wi-Fi",
                    value = wifiText(ui),
                    selected = selected,
                    modifier = slot
                )
                1 -> ValueRow(
                    title = "蓝牙",
                    value = bluetoothText(ui),
                    selected = selected,
                    modifier = slot
                )
                2 -> ValueRow(
                    title = "移动数据",
                    value = if (network.mobileConnected) "已连接" else "未连接",
                    selected = selected,
                    modifier = slot
                )
                else -> ValueRow(
                    title = "直接拨号",
                    value = if (ui.directDial) "开·直拨" else "关·拨号盘",
                    selected = selected,
                    modifier = slot
                )
            }
        }
        // 两个按钮不参与均分，矮屏上文字才不会被上下裁掉
        ActionRow("前往 Wi-Fi 设置", focused = ui.networkIndex == 4, onClick = { touch.onRowTap(4) })
        ActionRow("前往蓝牙设置", focused = ui.networkIndex == 5, onClick = { touch.onRowTap(5) })
        Mono("开关请走下面的系统设置", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

/** Wi-Fi 行：连上时带上 IPv4，取不到地址就只显示「已连接」 */
private fun wifiText(ui: UiState): String {
    val network = ui.network
    if (!network.wifiConnected) return "未连接"
    return if (network.wifiIp.isBlank()) "已连接" else "已连接 ${network.wifiIp}"
}

/** 蓝牙行：Android 12 起读开关要 BLUETOOTH_CONNECT，读不到就如实说 */
private fun bluetoothText(ui: UiState): String {
    val network = ui.network
    if (!network.bluetoothReadable) return "受限·需权限"
    return if (network.bluetoothOn) "已开启" else "已关闭"
}
