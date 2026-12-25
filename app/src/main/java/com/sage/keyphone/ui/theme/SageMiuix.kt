package com.sage.keyphone.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * MIUIx 主题（v1.4.0）：把液晶屏的浅绿灰底 / 深墨字映射到 MIUIx 的颜色角色上。
 *
 * 不引入默认的蓝白 HyperOS 配色——这台机器的界面仍是「液晶屏」，
 * 只是借用 MIUIx 的组件形态（Switch、TextField、Button、触摸波纹等）。
 * 颜色角色与 ScreenLight / ScreenInk / ScreenDim 对齐，组件和原有 Mono 文字放在一起不突兀。
 */
private val SageMiuixColors = lightColorScheme(
    primary = ScreenInk,
    onPrimary = ScreenLight,
    primaryVariant = ScreenInk,
    onPrimaryVariant = ScreenLight,
    disabledPrimary = ScreenDim.copy(alpha = 0.35f),
    disabledOnPrimary = ScreenLight.copy(alpha = 0.7f),
    disabledPrimaryButton = ScreenInk.copy(alpha = 0.08f),
    disabledOnPrimaryButton = ScreenDim.copy(alpha = 0.6f),
    disabledPrimarySlider = ScreenDim.copy(alpha = 0.25f),
    primaryContainer = ScreenInk,
    onPrimaryContainer = ScreenLight,
    secondary = ScreenInk.copy(alpha = 0.16f),
    onSecondary = ScreenInk,
    secondaryVariant = ScreenInk.copy(alpha = 0.08f),
    onSecondaryVariant = ScreenInk,
    disabledSecondary = ScreenInk.copy(alpha = 0.05f),
    disabledOnSecondary = ScreenDim.copy(alpha = 0.5f),
    disabledSecondaryVariant = ScreenInk.copy(alpha = 0.04f),
    disabledOnSecondaryVariant = ScreenDim.copy(alpha = 0.45f),
    secondaryContainer = ScreenInk.copy(alpha = 0.08f),
    onSecondaryContainer = ScreenInk,
    secondaryContainerVariant = ScreenInk.copy(alpha = 0.06f),
    onSecondaryContainerVariant = ScreenDim,
    tertiaryContainer = ScreenInk.copy(alpha = 0.10f),
    onTertiaryContainer = ScreenInk,
    tertiaryContainerVariant = ScreenInk.copy(alpha = 0.07f),
    background = ScreenLight,
    onBackground = ScreenInk,
    onBackgroundVariant = ScreenDim,
    surface = ScreenLight,
    onSurface = ScreenInk,
    surfaceVariant = ScreenLight,
    onSurfaceSecondary = ScreenDim,
    onSurfaceVariantSummary = ScreenDim,
    onSurfaceVariantActions = ScreenDim,
    disabledOnSurface = ScreenDim.copy(alpha = 0.4f),
    outline = ScreenInk.copy(alpha = 0.30f),
    dividerLine = ScreenInk.copy(alpha = 0.18f),
    surfaceContainer = ScreenInk.copy(alpha = 0.05f),
    onSurfaceContainer = ScreenInk,
    onSurfaceContainerVariant = ScreenDim,
    surfaceContainerHigh = ScreenInk.copy(alpha = 0.09f),
    onSurfaceContainerHigh = ScreenDim,
    surfaceContainerHighest = ScreenInk.copy(alpha = 0.12f),
    onSurfaceContainerHighest = ScreenInk,
    windowDimming = Color.Black.copy(alpha = 0.30f)
)

/** 显示区统一包一层 MIUIx 主题；只有显示区用，键盘区保持原样 */
@Composable
fun SageMiuixTheme(content: @Composable () -> Unit) {
    MiuixTheme(colors = SageMiuixColors, content = content)
}
