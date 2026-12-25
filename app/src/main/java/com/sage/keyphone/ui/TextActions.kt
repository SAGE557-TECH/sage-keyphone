package com.sage.keyphone.ui

/**
 * 屏幕内输入框的写回通道。
 *
 * 按键机的界面层不持有业务状态（状态全在 ViewModel），但 BasicTextField 需要一个
 * `onValueChange(text)` 才能把系统键盘/硬件键盘打进来的字交出去。
 * 与其把整个 ViewModel 传进每个 Composable，不如只传这一组函数——
 * 界面能做的事被明确限制在「改这几个字段」上，测试与排查也简单。
 */
data class TextActions(
    /** 通讯录搜索框 */
    val onContactQuery: (String) -> Unit = {},
    /** 联系人编辑：姓名 */
    val onEditingName: (String) -> Unit = {},
    /** 联系人编辑：号码 */
    val onEditingNumber: (String) -> Unit = {},
    /** 写短信：收件人 */
    val onSmsRecipient: (String) -> Unit = {},
    /** 写短信 / 记事本：正文 */
    val onDraft: (String) -> Unit = {},
    /** v1.4.0：搜索 Lite 的关键词框 */
    val onSearchQuery: (String) -> Unit = {}
)
