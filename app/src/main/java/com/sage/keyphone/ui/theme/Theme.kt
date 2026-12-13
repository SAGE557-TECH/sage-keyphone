package com.sage.keyphone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 机身与键盘：接近深灰塑料，避免纯黑在 OLED 上与小屏边框糊在一起
val PhoneBody = Color(0xFF17191C)
val KeypadBody = Color(0xFF101214)
val KeyFace = Color(0xFF2B3034)
val KeyText = Color(0xFFE7EBED)
val KeyTextDim = Color(0xFF8B959B)
val DialGreen = Color(0xFF2E7D4F)
val HangupRed = Color(0xFFB33A2E)

// 屏幕：类液晶的浅绿灰底 + 深墨字，对比度高且不刺眼
val ScreenLight = Color(0xFFDDE5CC)
val ScreenBezel = Color(0xFF0A0C0D)
val ScreenInk = Color(0xFF1C2416)
val ScreenDim = Color(0xFF5B6B4D)

// 通用尺寸，散落的 dp 数值集中在这里
val KeyGap = 6.dp
val KeyRadius = 12.dp

/**
 * 机身左右内容留白。屏幕内的文字与键盘上的按键共用这一条基准线：
 * 屏幕 8(外) + 3(边框) + 7(内) = 18，键盘 18，两者边缘才真正对齐。
 */
val SideInset = 18.dp

/**
 * 界面缩放档位。屏幕区与键盘区各有一个字号系数：
 * 键盘由手指按压，键帽高度有限，系数增幅比屏幕区小，避免文字把键撑满。
 * 枚举顺序即设置页左右键切换的顺序。
 */
enum class UiScale(
    val label: String,
    val lcd: Float,
    val key: Float
) {
    SMALL("小", 1.25f, 1.0f),
    NORMAL("标准", 1.5f, 1.15f),
    LARGE("大", 1.75f, 1.28f),
    XLARGE("特大", 2.0f, 1.4f);

    /** 按步长切换档位，两端回绕，用户左右键连按也不会卡住 */
    fun shift(step: Int): UiScale {
        val all = values()
        return all[((ordinal + step) % all.size + all.size) % all.size]
    }

    companion object {
        /** 从存档读档位，非法值或首次启动回落到标准档 */
        fun fromName(name: String?): UiScale =
            values().firstOrNull { it.name == name } ?: NORMAL
    }
}

/**
 * 当前缩放档位。由 PhoneScreen 在组合时按 UiState 提供，
 * 字号工具函数从这里取系数，因此切档后整棵界面立即重排。
 */
val LocalUiScale = staticCompositionLocalOf { UiScale.NORMAL }

/** 屏幕区字号统一入口：基准值 × 当前档位系数，带 8f 下限避免脚注小到看不清 */
@Composable
fun lcdSp(base: Float): TextUnit =
    (base.coerceAtLeast(8f) * LocalUiScale.current.lcd).sp

/** 键盘区字号统一入口，系数与屏幕区分开，各自调整互不影响 */
@Composable
fun keySp(base: Float): TextUnit =
    (base.coerceAtLeast(8f) * LocalUiScale.current.key).sp

@Composable
fun RetroPhoneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = DialGreen,
            background = PhoneBody,
            surface = KeypadBody,
            onSurface = KeyText
        ),
        content = content
    )
}
