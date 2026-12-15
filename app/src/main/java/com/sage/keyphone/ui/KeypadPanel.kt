package com.sage.keyphone.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.keySp
import com.sage.keyphone.logic.PhoneViewModel
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.theme.DialGreen
import com.sage.keyphone.ui.theme.HangupRed
import com.sage.keyphone.ui.theme.KeyFace
import com.sage.keyphone.ui.theme.KeyGap
import com.sage.keyphone.ui.theme.KeyRadius
import com.sage.keyphone.ui.theme.KeyText
import com.sage.keyphone.ui.theme.KeyTextDim
import com.sage.keyphone.ui.theme.KeypadBody
import com.sage.keyphone.ui.theme.SideInset
import com.sage.keyphone.util.SoundVibrate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 按下后变亮的时长 */
private const val BRIGHT_MS = 80L

/** 按下时的缩放比例 */
private const val PRESS_SCALE = 0.92f

/** 方向键的四个方向 */
private enum class Arrow { UP, DOWN, LEFT, RIGHT }

/**
 * 键盘区。
 *
 * 软键与通话键不再各占一整行，而是嵌进方向十字的四个空角：
 * 左上「选项」、右上「返回」、左下「拨号」、右下「挂断」，中间保持 ▲ ▼ ◀ ▶ + OK。
 * 这样键盘下半部分只剩一个 3×3 键块 + 数字区，行高统一，接近直板机的手感。
 */
@Composable
fun KeypadPanel(
    ui: UiState,
    viewModel: PhoneViewModel,
    sound: SoundVibrate,
    onLongHangup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val beep: () -> Unit = { sound.keyFeedback(null, ui.soundEnabled, ui.vibrateEnabled) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KeypadBody)
            // 与屏幕内容共用 SideInset，边缘键与屏幕软标签同宽
            .padding(horizontal = SideInset, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(3f),
            verticalArrangement = Arrangement.spacedBy(KeyGap)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KeyGap)
            ) {
                SoftKey(
                    // 键帽固定写「选项」：它对应的动作随屏幕左下角那格变（通知/清空/新建…），
                    // 键盘上印死一个具体功能名，换到别的界面就对不上了
                    label = "选项",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onSoftLeft
                )
                NavKey(
                    arrow = Arrow.UP,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onUp
                )
                SoftKey(
                    label = "返回",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onSoftRight,
                    onLong = viewModel::onSoftRightLong
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KeyGap)
            ) {
                NavKey(
                    arrow = Arrow.LEFT,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onLeft
                )
                OkKey(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onConfirm,
                    onLong = viewModel::onConfirmLong
                )
                NavKey(
                    arrow = Arrow.RIGHT,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onRight
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KeyGap)
            ) {
                CallKey(
                    label = "拨号",
                    faceColor = DialGreen,
                    flipped = false,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onGreenKey
                )
                NavKey(
                    arrow = Arrow.DOWN,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onDown
                )
                CallKey(
                    label = "挂断",
                    faceColor = HangupRed,
                    flipped = true,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onPress = beep,
                    onTap = viewModel::onRedKey,
                    onLong = onLongHangup
                )
            }
        }

        Spacer(Modifier.height(KeyGap))

        DigitGrid(
            ui = ui,
            viewModel = viewModel,
            sound = sound,
            modifier = Modifier
                .fillMaxWidth()
                .weight(4f)
        )
    }
}

// ------------------------------------------------------------------ 方向键

@Composable
private fun NavKey(
    arrow: Arrow,
    modifier: Modifier,
    onPress: () -> Unit,
    onTap: () -> Unit
) {
    PhoneKey(
        modifier = modifier,
        faceColor = KeyFace,
        onPress = onPress,
        onTap = onTap
    ) {
        ArrowIcon(arrow)
    }
}

@Composable
private fun OkKey(
    modifier: Modifier,
    onPress: () -> Unit,
    onTap: () -> Unit,
    onLong: (() -> Unit)? = null
) {
    PhoneKey(
        modifier = modifier,
        faceColor = Color(0xFF3A4247),
        shape = RoundedCornerShape(KeyRadius),
        onPress = onPress,
        onTap = onTap,
        onLong = onLong
    ) {
        Text(
            text = "OK",
            color = KeyText,
            fontSize = keySp(14f),
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

/** 三角形箭头用 Canvas 画，不依赖字体里的几何符号，任何机型渲染一致 */
@Composable
private fun ArrowIcon(arrow: Arrow) {
    Canvas(Modifier.size(17.dp)) {
        val width = size.width
        val height = size.height
        val path = Path().apply {
            when (arrow) {
                Arrow.UP -> {
                    moveTo(width / 2f, 0f)
                    lineTo(width, height)
                    lineTo(0f, height)
                }
                Arrow.DOWN -> {
                    moveTo(0f, 0f)
                    lineTo(width, 0f)
                    lineTo(width / 2f, height)
                }
                Arrow.LEFT -> {
                    moveTo(0f, height / 2f)
                    lineTo(width, height)
                    lineTo(width, 0f)
                }
                Arrow.RIGHT -> {
                    moveTo(width, height / 2f)
                    lineTo(0f, 0f)
                    lineTo(0f, height)
                }
            }
            close()
        }
        drawPath(path, color = KeyText)
    }
}

// ------------------------------------------------------------------ 软键与通话键

@Composable
private fun SoftKey(
    label: String,
    modifier: Modifier,
    onPress: () -> Unit,
    onTap: () -> Unit,
    onLong: (() -> Unit)? = null
) {
    PhoneKey(
        modifier = modifier,
        faceColor = Color(0xFF23282C),
        shape = RoundedCornerShape(KeyRadius),
        onPress = onPress,
        onTap = onTap,
        onLong = onLong
    ) {
        Text(
            text = label,
            color = KeyText.copy(alpha = 0.92f),
            fontSize = keySp(12f),
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun CallKey(
    label: String,
    faceColor: Color,
    flipped: Boolean,
    modifier: Modifier,
    onPress: () -> Unit,
    onTap: () -> Unit,
    onLong: (() -> Unit)? = null
) {
    PhoneKey(
        modifier = modifier,
        faceColor = faceColor,
        shape = RoundedCornerShape(KeyRadius),
        onPress = onPress,
        onTap = onTap,
        onLong = onLong
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            HandsetIcon(flipped)
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = keySp(12f),
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

/** 听筒图标：两端实心圆 + 一条圆头粗线，缩到 13dp 仍能看出是话筒；挂断时整体镜像 */
@Composable
private fun HandsetIcon(flipped: Boolean) {
    Canvas(Modifier.size(13.dp)) {
        val thickness = size.minDimension * 0.28f
        val head: Offset
        val tail: Offset
        if (flipped) {
            head = Offset(size.width * 0.30f, size.height * 0.30f)
            tail = Offset(size.width * 0.70f, size.height * 0.70f)
        } else {
            head = Offset(size.width * 0.70f, size.height * 0.30f)
            tail = Offset(size.width * 0.30f, size.height * 0.70f)
        }
        drawLine(Color.White, head, tail, strokeWidth = thickness, cap = StrokeCap.Round)
        drawCircle(Color.White, radius = thickness * 0.78f, center = head)
        drawCircle(Color.White, radius = thickness * 0.78f, center = tail)
    }
}

// ------------------------------------------------------------------ 数字区

@Composable
private fun DigitGrid(
    ui: UiState,
    viewModel: PhoneViewModel,
    sound: SoundVibrate,
    modifier: Modifier = Modifier
) {
    val rows = listOf("123", "456", "789", "*0#")
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(KeyGap)
    ) {
        rows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KeyGap)
            ) {
                row.forEach { key ->
                    DigitKey(
                        key = key,
                        ui = ui,
                        viewModel = viewModel,
                        sound = sound,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun DigitKey(
    key: Char,
    ui: UiState,
    viewModel: PhoneViewModel,
    sound: SoundVibrate,
    modifier: Modifier = Modifier
) {
    // 拼音模式下 1 键就是选字键：候选一出来就把标注换成「选字」，平时仍是空白
    val letters = when {
        key == '1' && ui.candidates.isNotEmpty() -> "选字"
        key == '*' && ui.pinyinMode -> "中/英"
        else -> t9Letters(key)
    }
    PhoneKey(
        modifier = modifier,
        faceColor = KeyFace,
        onPress = { sound.keyFeedback(key, ui.soundEnabled, ui.vibrateEnabled) },
        onTap = { viewModel.onDigit(key) },
        // v1.3.4：数字 1~9 长按在桌面删对应格子；0 仍是原来的长按动作
        onLong = when {
            key == '0' -> ({ viewModel.onLongZero() })
            key in '1'..'9' -> ({ viewModel.onDigitLong(key.toString()) })
            else -> null
        }
    ) {
        // v1.2.0 键面排法：左边大数字、右边 T9 字母。
        // 之前数字在上、字母在下，两行挤在方形键面里，数字只能写小；
        // 改成一左一右之后数字可以放大一号，字母也不丢——老人先看数字，找字母的人看右边。
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = key.toString(),
                color = KeyText,
                fontSize = keySp(21f),
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Start,
                modifier = Modifier.weight(1f)
            )
            if (letters.isNotEmpty()) {
                Text(
                    text = letters,
                    color = KeyTextDim,
                    fontSize = keySp(9f),
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/** 键帽下方的 T9 标注，任何界面都必须保留，不得隐藏 */
private fun t9Letters(key: Char): String = when (key) {
    '2' -> "ABC"
    '3' -> "DEF"
    '4' -> "GHI"
    '5' -> "JKL"
    '6' -> "MNO"
    '7' -> "PQRS"
    '8' -> "TUV"
    '9' -> "WXYZ"
    '0' -> "空格"
    '*' -> "Aa"
    '#' -> "符号"
    else -> ""
}

// ------------------------------------------------------------------ 通用按键

/**
 * 所有键共用的手感：按下缩到 0.92 并变亮 80ms，同时触发按键音与 15ms 振动。
 * 音效与振动在「按下瞬间」触发而不是抬手，符合实体按键的直觉。
 *
 * 回调通过 rememberUpdatedState 转发，避免 pointerInput(Unit) 捕获到首次组合时的旧闭包，
 * 否则开关关闭后仍然会响/振。
 */
@Composable
private fun PhoneKey(
    modifier: Modifier,
    faceColor: Color,
    onPress: () -> Unit,
    onTap: () -> Unit,
    shape: Shape = RoundedCornerShape(KeyRadius),
    onLong: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    var bright by remember { mutableStateOf(false) }
    // 手势内的「长按已发生」标记。必须声明在 pointerInput 外面：
    // remember 是 Composable 调用，不能写在手势回调里
    val longPressed = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val currentPress by rememberUpdatedState(onPress)
    val currentTap by rememberUpdatedState(onTap)
    val currentLong by rememberUpdatedState(onLong)

    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESS_SCALE else 1f,
        animationSpec = tween(durationMillis = 80),
        label = "keyScale"
    )
    val face = if (bright) lerp(faceColor, Color.White, 0.22f) else faceColor

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(face)
            .pointerInput(Unit) {
                // 本次手势是否已经走过长按。Compose 的长按分支同样以「释放」结束手势，
                // tryAwaitRelease() 会返回 true，不记这个标记就会长按完再补一次短按：
                // 拨号页长按 0 会得到「0+」，记事本长按确认会先开详情再删。
                detectTapGestures(
                    onPress = {
                        pressed = true
                        bright = true
                        longPressed.value = false
                        currentPress()
                        scope.launch {
                            delay(BRIGHT_MS)
                            bright = false
                        }
                        val released = tryAwaitRelease()
                        pressed = false
                        if (released && !longPressed.value) currentTap()
                    },
                    onLongPress = {
                        longPressed.value = true
                        currentLong?.invoke()
                    }
                )
            }
            // 自绘按键没有 clickable 语义：读屏时既听不出这是按钮，也无法激活。
            // 补一条按钮语义与点击动作，TalkBack 双击时走同一个短按回调。
            .semantics {
                role = Role.Button
                onClick {
                    currentTap()
                    true
                }
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
