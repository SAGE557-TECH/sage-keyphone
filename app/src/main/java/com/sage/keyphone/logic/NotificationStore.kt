package com.sage.keyphone.logic

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 一条系统通知在界面上的样子。
 * key 用「包名:通知 id」：同一条通知更新内容时是替换而不是又插一条。
 */
data class RetroNotification(
    val key: String,
    val app: String,
    val title: String,
    val text: String,
    val timeMs: Long
)

/**
 * 通知的单例仓库。
 *
 * 通知监听服务由系统拉起，生命周期和 Activity 完全无关；
 * 界面也不直接碰服务实例，两边都只认这个仓库，读侧是 StateFlow。
 * 只存在内存里，退出应用即清空——通知内容属于隐私，不落盘。
 */
object NotificationStore {

    /**
     * 只有通知监听服务才有能力动系统通知栏，界面拿不到服务实例，
     * 所以由服务实现这个接口、连上时挂进来，断开时摘掉。
     */
    interface SystemNotifier {
        /** 尽力清空系统通知栏（部分 ROM 会忽略，清了不一定掉） */
        fun clearAll()

        /** 系统通知栏里还有多少条能清的（常驻的不算），用于清完回读校验 */
        fun clearableCount(): Int

        /**
         * 打开指定 key 的通知对应的应用。
         * 优先发送通知自带的 contentIntent，失败则按包名拉起；返回是否成功。
         * 只有服务拿得到 PendingIntent，所以实现放在服务里。
         */
        fun launchByKey(key: String): Boolean
    }

    /** 最多留多少条：再多也不会翻，还会让列表滚动变笨 */
    const val LIMIT: Int = 20

    private val _items = MutableStateFlow<List<RetroNotification>>(emptyList())
    val items: StateFlow<List<RetroNotification>> = _items.asStateFlow()

    private var systemNotifier: SystemNotifier? = null

    /**
     * 服务是否处于连接状态。
     *
     * 授权了不等于连上了：重装 APK、被系统回收之后，服务会掉线而授权还在，
     * 界面这时看到的是「暂无通知」——和「真的没人发消息」长得一模一样。
     * 界面据此换一句提示，用户才知道该去系统设置里重开一次。
     */
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    fun bindSystemNotifier(notifier: SystemNotifier?) {
        systemNotifier = notifier
        _connected.value = notifier != null
    }

    /** 新通知插到最前；同 key 的先删旧的，保证不重复 */
    fun post(item: RetroNotification) {
        _items.update { current ->
            (listOf(item) + current.filterNot { it.key == item.key }).take(LIMIT)
        }
    }

    fun remove(key: String) {
        _items.update { current -> current.filterNot { it.key == key } }
    }

    fun clear() {
        _items.value = emptyList()
    }

    /**
     * 清空一切：先清本机列表，再顺手清掉系统通知栏。
     * 返回 true 表示服务在线、系统通知栏那边已经动手；false 表示只清了本机这一份（没授权/服务未连）。
     *
     * 顺序很重要：先清列表，系统回调 onNotificationRemoved 再来逐条 remove 时
     * 列表已经空了，不会出现清到一半又被插回来的画面。
     */
    fun clearAll(): Boolean {
        _items.value = emptyList()
        val notifier = systemNotifier ?: return false
        runCatching { notifier.clearAll() }
        return true
    }

    /** 系统通知栏里还有多少条能清的；服务不在线返回 0（无从判断，不误报） */
    fun clearableCount(): Int =
        systemNotifier?.let { runCatching { it.clearableCount() }.getOrDefault(0) } ?: 0

    /** 打开一条通知对应的应用；服务不在线时返回 false */
    fun launch(key: String): Boolean =
        systemNotifier?.let { runCatching { it.launchByKey(key) }.getOrDefault(false) } ?: false
}
