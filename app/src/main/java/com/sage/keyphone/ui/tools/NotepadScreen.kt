package com.sage.keyphone.ui.tools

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.NOTE_PREVIEW_LENGTH
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.HairLine
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.MessageBlock
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.MonoBlock
import com.sage.keyphone.ui.PinyinBar
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val noteTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

/** 笔记列表：首行前 20 个字符 + 保存时间 */
@Composable
fun NoteListScreen(ui: UiState) {
    if (ui.notes.isEmpty()) {
        MessageBlock(title = "暂无笔记", detail = "本机还没有笔记")
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mono("记事本 ${ui.noteIndex + 1}/${ui.notes.size}", lcdSp(10f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono("长按确认删除", lcdSp(8f), ScreenDim)
        }
        Spacer(Modifier.height(2.dp))
        LcdList(
            itemCount = ui.notes.size,
            selectedIndex = ui.noteIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val note = ui.notes[index]
            ListRow(
                title = notePreview(note.content),
                subtitle = noteTimeFormat.format(Date(note.timestamp)),
                selected = index == ui.noteIndex
            )
        }
    }
}

/** 正文编辑：拼音与多击共用同一套输入法，确认键保存，右软键删字，长按右软键回列表 */
@Composable
fun NoteEditScreen(ui: UiState) {
    val scroll = rememberScrollState()
    LaunchedEffect(ui.noteDraft) {
        withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono(if (ui.noteEditingAt == 0L) "新建笔记" else "笔记内容", lcdSp(10f), ScreenDim)
            if (ui.pinyinDigits.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Mono(ui.pinyinTitle, lcdSp(10f), ScreenInk)
            }
            Spacer(Modifier.weight(1f))
            Mono(ui.inputModeLabel, lcdSp(9f), ScreenDim)
            Spacer(Modifier.width(6.dp))
            Mono("${ui.noteDraft.length}字", lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(3.dp))
        HairLine()
        PinyinBar(ui)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scroll)
                .padding(top = 4.dp)
        ) {
            if (ui.noteDraft.isEmpty()) {
                Mono("输入内容", lcdSp(12f), ScreenDim)
            } else {
                MonoBlock(ui.noteDraft, lcdSp(12f), ScreenInk)
            }
        }
        Mono("长按返回键回列表", lcdSp(8f), ScreenDim)
    }
}

/** 取首行并截断，超长补省略号；换行符不进列表 */
private fun notePreview(content: String): String {
    val firstLine = content.lineSequence().firstOrNull()?.trim().orEmpty()
    return if (firstLine.length > NOTE_PREVIEW_LENGTH) {
        firstLine.take(NOTE_PREVIEW_LENGTH) + "…"
    } else {
        firstLine
    }
}
