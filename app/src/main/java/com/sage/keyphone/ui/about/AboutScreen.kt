package com.sage.keyphone.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.ABOUT_ROW_COUNT
import com.sage.keyphone.logic.Changelog
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.EvenList
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.ValueRow
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.theme.lcdSp

/**
 * 关于应用（v1.3.0 重写）。
 *
 * 原来把「隐私政策」和「开源许可」揉在一页叫「法律信息」，两类读者被混在一起：
 * 想确认权限用途的人要看一堆依赖名，想看许可证的人要翻一遍隐私声明。
 * 现在按 [UiState.aboutSection] 分成三个独立页：
 * 0 主页 · 1 更新日志 · 2 隐私政策 · 3 开源许可。
 *
 * 关于页显示版本号是对的（有人报 Bug 需要它）；**更新日志里不再写版本号**——
 * 对使用者来说只有一个当前版本，版本号只会把本来就窄的屏幕挤得更满。
 */
@Composable
fun AboutScreen(ui: UiState) {
    when (ui.aboutSection) {
        1 -> ChangelogSection(ui)
        2 -> DocumentSection(
            title = "隐私政策",
            lines = PRIVACY_LINES
        )
        3 -> DocumentSection(
            title = "开源许可",
            lines = LICENSE_LINES
        )
        else -> AboutHome(ui)
    }
}

@Composable
private fun AboutHome(ui: UiState) {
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
        // 12 项用 EvenList 均分高度放不下（最后两行会被裁掉），改用可滚动列表：
        // 行高固定、光标移动时自动滚到可见位置，小屏也不丢项。
        LcdList(
            itemCount = ABOUT_ROW_COUNT,
            selectedIndex = ui.aboutIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val selected = index == ui.aboutIndex
            val slot = Modifier.fillMaxWidth()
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
                4 -> ValueRow("屏幕", "${info.screenPx} px", selected, modifier = slot)
                5 -> ValueRow("更新日志", "查看", selected, modifier = slot)
                6 -> ValueRow("隐私政策", "查看", selected, modifier = slot)
                7 -> ValueRow("开源许可", "查看", selected, modifier = slot)
                8 -> ValueRow(
                    "崩溃日志",
                    if (ui.crashCount > 0) "${ui.crashCount} 条 · 分享" else "没有记录",
                    selected,
                    modifier = slot,
                    muted = ui.crashCount == 0
                )
                9 -> ValueRow("关于项目", "GitHub", selected, modifier = slot)
                10 -> ValueRow("分享应用", "发送链接", selected, modifier = slot)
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

/**
 * 更新日志：按要点逐行滚，不显示版本号与日期。
 * 内容来自 [Changelog]，不在界面里解析 markdown——小屏上 `#`、`**` 比正文还显眼。
 */
@Composable
private fun ChangelogSection(ui: UiState) {
    Column(Modifier.fillMaxSize()) {
        Mono("更新日志", lcdSp(11f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        LcdList(
            itemCount = Changelog.rows.size,
            selectedIndex = ui.changelogIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val row = Changelog.rows[index]
            val selected = index == ui.changelogIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (selected) ScreenInk else Color.Transparent)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.Top
            ) {
                Mono(
                    text = if (row.isHeader) "■" else "·",
                    lcdSp(if (row.isHeader) 10f else 9f),
                    if (selected) ScreenLight else ScreenDim
                )
                Spacer(Modifier.width(4.dp))
                // 更新日志是完整句子，用可换行的 Text 而不是单行 Mono：
                // 单行会加省略号，用户看不到后半句，等于没写
                Text(
                    text = row.text,
                    color = if (selected) ScreenLight else ScreenInk,
                    fontSize = lcdSp(if (row.isHeader) 12f else 10.5f),
                    fontWeight = if (row.isHeader) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = lcdSp(14f),
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Mono("上下键滚动，红键返回", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

/** 纯文本页：隐私政策 / 开源许可共用，内容不同。整页可上下滚动 */
@Composable
private fun DocumentSection(title: String, lines: List<String>) {
    Column(Modifier.fillMaxSize()) {
        Mono(title, lcdSp(11f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                lines.forEach { line ->
                    Text(
                        text = line,
                        color = if (line.startsWith("#")) ScreenInk else ScreenDim,
                        fontSize = if (line.startsWith("#")) lcdSp(10f) else lcdSp(9f),
                        fontWeight = if (line.startsWith("#")) FontWeight.Bold else FontWeight.Normal,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = lcdSp(13f),
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }
        Mono("上下键滚动，红键返回", lcdSp(8f), ScreenDim)
        Spacer(Modifier.height(2.dp))
    }
}

/** 以 # 开头的是小标题，其余是正文 */
private val PRIVACY_LINES: List<String> = listOf(
    "# 一句话",
    "本应用不采集、不上传任何个人数据。没有账号，没有埋点，没有广告 SDK。",
    "",
    "# 数据存在哪",
    "通讯录、笔记、通话记录、设置项全部存在本机：",
    "· 本地联系人、笔记 → 应用私有数据库（SQLite / Room）",
    "· 壁纸、录音、崩溃日志 → 应用私有目录",
    "· 卸载应用时，以上数据一并删除",
    "",
    "# 各项权限用来做什么",
    "· 通讯录读取：把系统联系人与本地通讯录合并显示；不写入系统通讯录",
    "· 读取通话记录：在「通话记录」里显示最近通话；只能读，不能删",
    "· 拨打电话：绿键直接拨号；不申请通话录音能力",
    "· 相机 / 麦克风：只在打开相机、录音机时使用，退出即释放",
    "· 照片与媒体：扫描图库、音乐、视频；只读取，修改仅在文件管理里进行",
    "· 短信读取：展示收件箱；发送短信会唤起系统短信应用，由它发送",
    "· 通知使用权：读取通知内容用于「通知」入口与清理；不上传",
    "· 所有文件访问：仅用于文件管理里删除、新建、复制、剪切、粘贴",
    "· 无障碍服务：系统动作（锁屏、下拉通知栏、最近任务），以及桌面「视频通话 / 语音通话」",
    "  自动点击微信里的 3 个位置（+ → 视频通话 → 拨通）；只接收微信窗口状态，",
    "  不读取聊天内容、不收集不上传",
    "",
    "# 联网",
    "应用自身不发起任何网络请求；只有两处由你主动打开时会联网：",
    "· 「看电视」用系统 WebView 加载所选的直播网页",
    "· 「更多应用」里由你点击的外部网页",
    "微信快速通话在本机完成，不需要联网权限（微信自身联网除外）。",
    "分享功能由系统分享面板完成，内容由你自己选择发给谁。"
)

private val LICENSE_LINES: List<String> = listOf(
    "# 本应用",
    "SAGE 按键机，以 Apache License 2.0 发布，源码在 GitHub：",
    "github.com/SAGE557-TECH/sage-keyphone",
    "可自由使用、修改与再分发，保留版权与许可声明即可。",
    "参与改进见仓库 CONTRIBUTING.md。",
    "",
    "# 第三方组件",
    "以下组件随本应用一起分发，版权归各自作者所有：",
    "· AndroidX Core / Activity / Lifecycle — Apache License 2.0",
    "· Jetpack Compose / Material 3 — Apache License 2.0",
    "· Room（含 room-ktx、KSP 生成代码）— Apache License 2.0",
    "· CameraX（camera2 / lifecycle / view / video）— Apache License 2.0",
    "· Coil（coil-compose）— Apache License 2.0",
    "· Kotlin 标准库与协程 — Apache License 2.0",
    "· pinyin4j — Mozilla Public License 1.1",
    "· MIUIx（top.yukonga.miuix.kmp）— Apache License 2.0",
    "· 看电视的频道表与全屏尝试思路参考 elder-launcher — MIT License",
    "",
    "# 开源许可全文",
    "Apache License 2.0：www.apache.org/licenses/LICENSE-2.0",
    "Mozilla Public License 1.1：www.mozilla.org/MPL/1.1/",
    "MIT License：opensource.org/licenses/MIT",
    "",
    "# 字体与图标",
    "界面使用系统等宽字体；主菜单图标来自 Material Icons（Apache 2.0），",
    "「更多应用」里的三个图标为本项目自绘的矢量图。"
)
