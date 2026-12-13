package com.sage.keyphone.ui.messages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sage.keyphone.logic.PermissionState
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.LcdList
import com.sage.keyphone.ui.ListRow
import com.sage.keyphone.ui.MessageBlock
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.ui.MonoBlock
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.lcdSp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 短信列表的时间：老人只关心哪天、几点，年份省掉 */
private val smsTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

/**
 * 短信收件箱：读系统短信库，只读不改。
 * 同一号码的短信归成一个会话，像聊天列表一样显示「与 xxx 的对话」，
 * 一行两行字——上面是谁、下面最新一条内容，翻到一眼就知道要不要点开。
 */
@Composable
fun SmsListScreen(ui: UiState) {
    val conversations = ui.smsConversations
    Column(Modifier.fillMaxSize()) {
        Mono("短信  ${conversations.size} 个对话", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        when {
            ui.smsPermission == PermissionState.DENIED ->
                MessageBlock(title = "没有读取短信的权限", detail = "左软键可去系统设置里开启")
            ui.smsPermission != PermissionState.GRANTED && ui.smsMessages.isEmpty() ->
                MessageBlock(title = "需要读取短信", detail = "允许后就能在这里看收到的短信")
            conversations.isEmpty() ->
                MessageBlock(title = "收件箱是空的", detail = "收到的短信会出现在这里")
            else -> LcdList(
                itemCount = conversations.size,
                selectedIndex = ui.smsIndex,
                modifier = Modifier.weight(1f)
            ) { index ->
                val conversation = conversations[index]
                ListRow(
                    title = "与 ${conversation.title} 的对话${if (conversation.count > 1) "（${conversation.count}）" else ""}",
                    subtitle = "${smsTimeFormat.format(Date(conversation.latest.dateMs))}  ${oneLine(conversation.latest.body)}",
                    selected = index == ui.smsIndex
                )
            }
        }
    }
}

/**
 * 短信会话详情：同一号码的短信按时间从旧到新排成聊天记录。
 * 顶部是对方姓名/号码，正文整块可滚动，不截断——老人看短信最怕「看不全」。
 */
@Composable
fun SmsDetailScreen(ui: UiState) {
    val sms = ui.detailedSms
    if (sms == null) {
        MessageBlock(title = "短信已失效", detail = "箱里已经没有这条了")
        return
    }
    val thread = ui.detailThread
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
    ) {
        Mono("与 ${sms.title} 的对话", lcdSp(13f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Mono("${sms.address}   ${thread.size} 条", lcdSp(9f), ScreenDim)
        Spacer(Modifier.height(6.dp))
        thread.forEach { item ->
            Mono(smsTimeFormat.format(Date(item.dateMs)), lcdSp(8f), ScreenDim)
            MonoBlock(item.body.ifBlank { "（内容为空）" }, lcdSp(11f), ScreenInk)
            Spacer(Modifier.height(5.dp))
        }
    }
}

/** 列表里只留第一行，换行会把一行撑成两行，把别人的短信挤出屏幕 */
private fun oneLine(body: String): String = body.replace('\n', ' ').trim()
