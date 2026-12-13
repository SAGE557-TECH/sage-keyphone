package com.sage.keyphone.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.TextUnit
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk

/**
 * 屏幕里的真实输入框（v1.1.0）。
 *
 * 为什么用 BasicTextField 而不是继续自己画字符串：
 * - 光标、选区、输入法组词都由系统负责，中文、英文、大小写切换不再靠一套自制状态机撑；
 * - 硬件键盘（模拟器、外接键盘）与系统软键盘都能直接打字，T9 键盘仍照常可用；
 * - 焦点交给 [FocusRequester] 管，`OK/上下` 切换字段时输入法跟着走，不会“看着在编辑却不收字”。
 *
 * 两个刻意的取舍：
 * 1. 进界面自动聚焦，但**不**自动弹软键盘——屏幕只有几行高，一弹就看不见内容；
 *    手指点一下输入框才调出系统键盘（`keyboard?.show()`）。
 * 2. 文本样式沿用液晶屏的等宽字与墨色，光标用实心矩形（`cursorBrush`），
 *    看起来仍是这台机器的界面，不像嵌了个别的 App。
 */
@Composable
fun LcdInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    fontSize: TextUnit,
    active: Boolean,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }

    /**
     * 输入框自己持有一份 [TextFieldValue]（文本 + 光标）。
     *
     * 只用 String 版本的 BasicTextField 时，外部（T9 键盘、拼音选字）往字段里追加字符后
     * 光标会停在位置 0，看起来像「字跑到光标前面去了」。这里在外部文本变化时
     * 主动把光标跟到末尾，用键盘输入时则保留用户自己的光标位置。
     */
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    LaunchedEffect(value) {
        if (fieldValue.text != value) {
            fieldValue = TextFieldValue(text = value, selection = TextRange(value.length))
        }
    }

    // 成为当前编辑字段时把焦点交给它；离开时不主动抢焦点，交给下一个字段自己申请
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        runCatching { focusRequester.requestFocus() }
        // Compose 拿到焦点后可能顺势弹一次输入法，等一帧再收回去
        withFrameNanos { }
        keyboard?.hide()
    }

    BasicTextField(
        value = fieldValue,
        onValueChange = {
            fieldValue = it
            if (it.text != value) onValueChange(it.text)
        },
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            // 点一下输入框：聚焦并呼出系统键盘；再点空白处由系统自行收起
            .pointerInput(Unit) {
                detectTapGestures {
                    runCatching { focusRequester.requestFocus() }
                    keyboard?.show()
                }
            },
        textStyle = TextStyle(
            color = ScreenInk,
            fontSize = fontSize,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        ),
        singleLine = singleLine,
        cursorBrush = SolidColor(if (focused) ScreenInk else Color.Transparent),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Mono(placeholder, fontSize, ScreenDim)
                }
                inner()
            }
        }
    )
}
