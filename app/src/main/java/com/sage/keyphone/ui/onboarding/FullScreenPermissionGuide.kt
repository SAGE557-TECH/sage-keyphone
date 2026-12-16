package com.sage.keyphone.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sage.keyphone.util.PermissionManager

private val GuideBackground = Color(0xFF0B0D0F)
private val GuideHighlight = Color(0xFFFFD60A)
private val GuideBody = Color(0xFFFFFFFF)
private val GuideNotice = Color(0xFFFF8A65)
private val GuideOnButton = Color(0xFF141414)
private val GuideCard = Color(0xFF16191D)

private const val BUTTON_WIDTH_RATIO = 0.88f

/**
 * 全屏触控引导：欢迎 → 隐私政策 → 权限申请 → 特色介绍(3 卡) → 开始使用。
 * 隐私页必须勾选同意才能继续；权限页一次申请全部运行时权限。
 *
 * v1.1.0：最后一页多一个可选的「开启无障碍服务」入口。
 * 它不是运行时权限，只能在系统设置里勾；缺了它红键就打不开后台，
 * 所以放在「开始使用」旁边，让用户此刻顺手就能开，不必等以后自己找。
 */
@Composable
fun FullScreenPermissionGuide(
    step: PermissionManager.Step,
    notice: String,
    onPrimaryClick: () -> Unit,
    onBack: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit = {},
    /** v1.2.0：最后一页的语音播报开关，默认关着，由用户自己选择打开 */
    ttsEnabled: Boolean = false,
    onToggleTts: () -> Unit = {}
) {
    BackHandler(enabled = true, onBack = onBack)

    // 勾选状态必须放在这里用 Compose 状态承载：之前塞进普通 object 字段，
    // 勾上了也不会触发按钮重组，按钮永远是灰的。状态提升到最外层最可靠。
    var policyAgreed by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GuideBackground)
            .systemBarsPadding()
    ) {
        // v1.3.5：顶部步骤条（欢迎页不显示）——老人走一步知道「到第几下了」
        GuideStepHeader(step)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center
        ) {
            when (step) {
                PermissionManager.Step.WELCOME -> WelcomePage()
                PermissionManager.Step.POLICY -> PolicyPage(
                    agreed = policyAgreed,
                    onAgreedChange = { policyAgreed = it }
                )
                PermissionManager.Step.PERMISSIONS -> PermissionsPage(notice)
                PermissionManager.Step.QUICK_CONTACTS -> QuickContactsPage()
                PermissionManager.Step.FEATURES -> FeaturesPage()
                PermissionManager.Step.FINISH -> FinishPage(
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    ttsEnabled = ttsEnabled,
                    onToggleTts = onToggleTts
                )
            }
        }

        GuideBottomButton(
            step = step,
            policyAgreed = policyAgreed,
            onPrimaryClick = onPrimaryClick
        )
    }
}

@Composable
private fun GuideStepHeader(step: PermissionManager.Step) {
    val order = PermissionManager.Step.values().toList()
    val index = order.indexOf(step)
    if (index <= 0) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "初始化设置",
                fontSize = 18.sp,
                color = GuideBody.copy(alpha = 0.6f),
                fontFamily = FontFamily.SansSerif
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${index + 1} / ${order.size}",
                fontSize = 18.sp,
                color = GuideHighlight,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            order.indices.forEach { i ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .background(
                            if (i <= index) GuideHighlight else GuideBody.copy(alpha = 0.14f),
                            RoundedCornerShape(3.dp)
                        )
                )
            }
        }
    }
}

@Composable
private fun WelcomePage() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        // 圆形徽标：径向渐变 + 亮边，比纯文字更有「开机」的仪式感
        Box(
            modifier = Modifier
                .size(176.dp)
                .background(
                    Brush.radialGradient(
                        listOf(GuideHighlight.copy(alpha = 0.30f), GuideHighlight.copy(alpha = 0.03f))
                    ),
                    CircleShape
                )
                .border(3.dp, GuideHighlight.copy(alpha = 0.85f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "SAGE",
                fontSize = 46.sp,
                color = GuideHighlight,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = "SAGE 按键机",
            fontSize = 46.sp,
            lineHeight = 56.sp,
            color = GuideHighlight,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "简单、好按、看得清",
            fontSize = 28.sp,
            color = GuideBody,
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("大按键", "大字体", "一键拨号").forEach { tag ->
                Text(
                    text = tag,
                    fontSize = 20.sp,
                    color = GuideBody.copy(alpha = 0.85f),
                    fontFamily = FontFamily.SansSerif,
                    modifier = Modifier
                        .background(GuideCard, RoundedCornerShape(50))
                        .border(1.dp, GuideBody.copy(alpha = 0.2f), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** 隐私政策：勾选状态由外层持有，底部按钮读同一份状态才会实时变亮 */
@Composable
private fun PolicyPage(
    agreed: Boolean,
    onAgreedChange: (Boolean) -> Unit
) {
    Text(
        text = "隐私政策声明",
        fontSize = 36.sp,
        color = GuideHighlight,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.SansSerif
    )
    Spacer(Modifier.height(18.dp))
    Text(
        text = "本应用不收集、不上传任何个人信息。通讯录、短信、相册仅在您授权后于本机读取，绝不外传。",
        fontSize = 26.sp,
        lineHeight = 40.sp,
        color = GuideBody,
        fontFamily = FontFamily.SansSerif
    )
    Spacer(Modifier.height(16.dp))
    Text(
        text = "相机、录音仅在您主动使用时开启；通知读取只用于在本机展示消息提醒。",
        fontSize = 26.sp,
        lineHeight = 40.sp,
        color = GuideBody,
        fontFamily = FontFamily.SansSerif
    )
    Spacer(Modifier.height(22.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onAgreedChange(!agreed) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = agreed,
            onCheckedChange = onAgreedChange,
            colors = CheckboxDefaults.colors(checkedColor = GuideHighlight)
        )
        Text(
            text = "我已阅读并同意隐私政策",
            fontSize = 26.sp,
            color = GuideBody,
            fontFamily = FontFamily.SansSerif
        )
    }
}

@Composable
private fun PermissionsPage(notice: String) {
    Text(
        text = "需要这些权限",
        fontSize = 36.sp,
        color = GuideHighlight,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.SansSerif
    )
    Spacer(Modifier.height(16.dp))
    PermissionLine("相机", "拍照和录像")
    PermissionLine("通讯录", "打电话、找联系人")
    PermissionLine("通知", "显示消息提醒")
    PermissionLine("照片与媒体", "看相册、听音乐")
    if (notice.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Text(notice, fontSize = 24.sp, color = GuideNotice, fontFamily = FontFamily.SansSerif)
    }
}

@Composable
private fun PermissionLine(name: String, reason: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "• $name",
            fontSize = 28.sp,
            color = GuideHighlight,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.SansSerif
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = reason,
            fontSize = 24.sp,
            color = GuideBody,
            fontFamily = FontFamily.SansSerif
        )
    }
}

private data class FeatureCard(val icon: String, val title: String, val desc: String, val tag: String)

@Composable
private fun FeaturesPage() {
    // v1.3.5：3 张 → 6 张，把这一年的新功能（常用号码、桌面九格/添加到桌面、控制中心、农历）补进来
    val pages = listOf(
        FeatureCard("📞", "一键拨号", "数字键盘直接按号码\n绿色键一键呼出", "通话"),
        FeatureCard("🔢", "常用号码", "待机按 1~9 直接显示是谁\n再按绿键拨打", "快捷"),
        FeatureCard("🧩", "桌面九宫格", "3×3 放常用应用\n微信「添加到桌面」也接得住", "新"),
        FeatureCard("🎛", "控制中心", "待机按 ↑ 打开\n音量亮度 5 档、字体、闹钟", "控制"),
        FeatureCard("📅", "日历带农历", "公历农历同屏\n初一、节气一目了然", "工具"),
        FeatureCard("🔊", "语音播报", "菜单、短信都能读出来\n看得清也听得见", "语音")
    )
    val pagerState = rememberPagerState(pageCount = { pages.size })
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "特色功能",
            fontSize = 34.sp,
            color = GuideHighlight,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.SansSerif
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "SAGE 按键机能做什么",
            fontSize = 20.sp,
            color = GuideBody.copy(alpha = 0.65f),
            fontFamily = FontFamily.SansSerif
        )
        Spacer(Modifier.height(14.dp))
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(352.dp)
        ) { page ->
            val f = pages[page]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF1D222B), GuideCard)),
                        RoundedCornerShape(28.dp)
                    )
                    .border(2.dp, GuideHighlight.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .background(GuideHighlight.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(f.icon, fontSize = 46.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = f.tag,
                    fontSize = 16.sp,
                    color = GuideHighlight.copy(alpha = 0.75f),
                    fontFamily = FontFamily.SansSerif
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    f.title,
                    fontSize = 32.sp,
                    color = GuideHighlight,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    f.desc,
                    fontSize = 22.sp,
                    lineHeight = 32.sp,
                    color = GuideBody,
                    fontFamily = FontFamily.SansSerif,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.Center) {
            repeat(pages.size) { index ->
                Box(
                    modifier = Modifier
                        .padding(4.dp)
                        .width(if (index == pagerState.currentPage) 26.dp else 10.dp)
                        .height(10.dp)
                        .background(
                            if (index == pagerState.currentPage) GuideHighlight else GuideBody.copy(alpha = 0.35f),
                            RoundedCornerShape(5.dp)
                        )
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "左右滑动查看 ${pagerState.currentPage + 1} / ${pages.size}",
            fontSize = 20.sp,
            color = GuideBody.copy(alpha = 0.7f),
            fontFamily = FontFamily.SansSerif
        )
    }
}

@Composable
private fun FinishPage(
    onOpenAccessibilitySettings: () -> Unit,
    ttsEnabled: Boolean,
    onToggleTts: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "准备就绪",
            fontSize = 42.sp,
            color = GuideHighlight,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.SansSerif
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = "点击下方按钮，开始使用 SAGE 按键机",
            fontSize = 28.sp,
            lineHeight = 42.sp,
            color = GuideBody,
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))

        // v1.2.0：语音播报开关。默认关闭（不初始化系统 TTS，不占内存、不偷跑语音引擎），
        // 想要「会说话的按键机」的人在这里一次打开，设置里还能改
        Text(
            text = "语音播报",
            fontSize = 24.sp,
            color = GuideBody,
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "开启后，整点报时、主菜单、拨号和联系人都会读出声音。不想听可以随时关掉。",
            fontSize = 22.sp,
            lineHeight = 32.sp,
            color = GuideBody.copy(alpha = 0.8f),
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onToggleTts,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(2.dp, if (ttsEnabled) GuideHighlight else GuideBody.copy(alpha = 0.45f)),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = if (ttsEnabled) GuideHighlight else GuideBody
            ),
            modifier = Modifier
                .fillMaxWidth(BUTTON_WIDTH_RATIO)
                .heightIn(min = 68.dp)
        ) {
            Text(
                text = if (ttsEnabled) "语音播报：已开启（点击关闭）" else "语音播报：已关闭（点击开启）",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif
            )
        }

        Spacer(Modifier.height(22.dp))
        // 可选步骤：不勾也能用，勾了待机下方向键才能下拉系统通知栏、红键才能打开后台
        Text(
            text = "可选：开启辅助服务",
            fontSize = 24.sp,
            color = GuideBody,
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "开启后，在主页按方向下键可拉出系统通知栏。只用于这一个动作。",
            fontSize = 22.sp,
            lineHeight = 32.sp,
            color = GuideBody.copy(alpha = 0.8f),
            fontFamily = FontFamily.SansSerif,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onOpenAccessibilitySettings,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(2.dp, GuideHighlight),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = GuideHighlight),
            modifier = Modifier
                .fillMaxWidth(BUTTON_WIDTH_RATIO)
                .heightIn(min = 76.dp)
        ) {
            Text(
                text = "去开启辅助服务",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif
            )
        }
    }
}

@Composable
private fun GuideBottomButton(
    step: PermissionManager.Step,
    policyAgreed: Boolean,
    onPrimaryClick: () -> Unit
) {
    // 隐私页未勾选同意时不允许继续（policyAgreed 是可观察状态，勾上即变亮）
    val enabled = step != PermissionManager.Step.POLICY || policyAgreed
    val buttonText = when (step) {
        PermissionManager.Step.WELCOME -> "点击进入"
        PermissionManager.Step.POLICY -> "同意并继续"
        PermissionManager.Step.PERMISSIONS -> "一键允许"
        // 这一页可设可跳，按钮就叫「下一步」
        PermissionManager.Step.QUICK_CONTACTS -> "下一步"
        PermissionManager.Step.FEATURES -> "下一步"
        PermissionManager.Step.FINISH -> "开始使用"
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Button(
            onClick = onPrimaryClick,
            enabled = enabled,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = GuideHighlight,
                contentColor = GuideOnButton,
                disabledContainerColor = GuideHighlight.copy(alpha = 0.3f)
            ),
            modifier = Modifier
                .fillMaxWidth(BUTTON_WIDTH_RATIO)
                .heightIn(min = 92.dp)
        ) {
            Text(
                text = buttonText,
                fontSize = 30.sp,
                lineHeight = 38.sp,
                color = GuideOnButton,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                fontFamily = FontFamily.SansSerif
            )
        }
        if (step == PermissionManager.Step.POLICY && !enabled) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "请先勾选同意",
                fontSize = 20.sp,
                color = GuideNotice,
                fontFamily = FontFamily.SansSerif
            )
        }
    }
}

