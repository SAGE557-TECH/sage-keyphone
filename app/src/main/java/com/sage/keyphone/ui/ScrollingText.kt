package com.sage.keyphone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.delay

/**
 * 单行超长自动滚动（跑马灯）。
 *
 * **为什么不用 `Modifier.basicMarquee()`**：它依赖 Text 测量出的溢出状态，而本项目的
 * [Mono] 固定了 `overflow = TextOverflow.Ellipsis` —— 文字在测量阶段就被截断并加了省略号，
 * marquee 判定「宽度够、没溢出」，于是永远不动。这个 bug 连续三个版本没修掉，
 * 就是因为一直在调 marquee 的参数，没碰 Ellipsis。
 *
 * 这里不依赖 Text 的内部判定，自己量、自己滚：
 * 1. `wrapContentWidth(unbounded = true)` 让文字按真实长度排版，不被容器约束；
 * 2. `onTextLayout` 拿到真实行宽，和容器宽度比较；
 * 3. 溢出时用 `graphicsLayer` 平移像素，滚到底停一会儿再从头开始。
 *
 * 不溢出时就是一个普通单行文本，不产生任何动画开销。
 */
@Composable
internal fun ScrollingText(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    /** 滚动速度（像素/秒）。低速是为了让老人跟得上 */
    speedPxPerSec: Float = 40f,
    /** 滚到底之后留白，再从头开始，避免首尾文字贴在一起 */
    gapPx: Float = 56f,
    modifier: Modifier = Modifier
) {
    var boxWidth by remember(text) { mutableIntStateOf(0) }
    var textWidth by remember(text) { mutableIntStateOf(0) }
    val offset = remember(text) { Animatable(0f) }

    val overflow = boxWidth > 0 && textWidth > boxWidth

    LaunchedEffect(text, overflow, boxWidth, textWidth) {
        offset.snapTo(0f)
        if (!overflow) return@LaunchedEffect
        val distance = (textWidth - boxWidth).toFloat() + gapPx
        // 按距离算时长，长标题不会因为距离长而滚得像飞；上下限防止极端值
        val durationMs = ((distance / speedPxPerSec) * 1000f).toInt().coerceIn(1500, 15000)
        while (true) {
            delay(1100) // 先让人看清开头
            offset.animateTo(-distance, animationSpec = tween(durationMs, easing = LinearEasing))
            delay(800)  // 滚到底停一下
            offset.snapTo(0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { boxWidth = it.width }
    ) {
        Text(
            text = text,
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false,
            // 必须 Visible：Ellipsis 会把文字截断，测量结果就等于容器宽度，滚动无从判断
            overflow = TextOverflow.Visible,
            // 用 Text 自带的 onTextLayout 拿真实行宽（Modifier 版本要额外 import，且受排版约束影响）。
            // wrapContentWidth(unbounded = true) 下 size.width 就是文字本身的宽度，不受容器限制。
            onTextLayout = { layout ->
                if (layout.lineCount > 0) textWidth = layout.size.width
            },
            modifier = Modifier
                .wrapContentWidth(unbounded = true)
                .graphicsLayer { translationX = offset.value }
        )
    }
}
