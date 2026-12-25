package com.sage.keyphone.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 显示区的触摸动作（v1.4.0）。
 *
 * 显示区原本只是「看一眼」的液晶屏：操作全靠下方实体键盘。
 * 现在把列表行、格子、底部软键文字都变成可点的，点了之后走的是**和按键完全相同的
 * ViewModel 入口**（onRowTap → 选光标 → onConfirm），不另写一套「触摸版逻辑」，
 * 这样键盘和触摸不会出现行为分叉。
 *
 * 用 CompositionLocal 传递而不是给每个界面加参数：
 * 共享组件（LcdList / EvenList / SoftKeyBar）要能直接拿到回调，
 * 而 50 多个界面 Composable 的签名不必跟着改。
 */
class DisplayTouch(
    /** 点了第 index 行/格：把光标移过去并执行确认动作（等同「选中 + 按 OK」） */
    val onRowTap: (Int) -> Unit = {},
    /** 点了屏幕左下角的软键文字 */
    val onSoftLeft: () -> Unit = {},
    /** 点了屏幕底部中间的软键文字 / 待机画面 */
    val onConfirm: () -> Unit = {},
    /** 点了屏幕右下角的软键文字 */
    val onSoftRight: () -> Unit = {}
)

/** 没包 Provider 时（预览、测试）退化为空实现，界面照常能渲染 */
val LocalDisplayTouch = staticCompositionLocalOf { DisplayTouch() }
