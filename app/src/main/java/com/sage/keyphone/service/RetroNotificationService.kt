package com.sage.keyphone.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sage.keyphone.logic.NotificationStore
import com.sage.keyphone.logic.RetroNotification

/**
 * 通知读取服务。
 *
 * 只在用户于系统设置里勾选「SAGE 按键机 通知读取」后才会被绑定，
 * 因此这里不做任何权限判断：能收到回调就说明已经授权。
 *
 * 服务与界面跨进程不共享内存，但同进程内共享单例，
 * 所以收到通知直接写 [NotificationStore]，界面订阅它即可。
 * 通知内容不落盘，进程结束就没了。
 */
class RetroNotificationService : NotificationListenerService(), NotificationStore.SystemNotifier {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        postFromStatusBar(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        NotificationStore.remove(keyOf(sbn))
    }

    /**
     * 服务刚被绑定时，把此刻仍在通知栏里的通知一次性收进来。
     * 不做这一步的话，用户授权前收到的通知永远看不到，
     * 因为监听回调只对「绑定之后新来的」生效。
     *
     * 顺带把「清空系统通知栏」的动作挂给 [NotificationStore]：
     * cancelAllNotifications 只有服务在连接状态才有效，这是唯一能拿到它的地方。
     */
    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationStore.bindSystemNotifier(this)
        val current = runCatching { activeNotifications }.getOrNull() ?: return
        for (sbn in current) postFromStatusBar(sbn)
    }

    /** 授权被收回或系统解绑：内存里的通知没有继续留着的理由 */
    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationStore.bindSystemNotifier(null)
        NotificationStore.clear()
    }

    /**
     * 清空系统通知栏。
     *
     * cancelAllNotifications() 是最直接的写法，但部分 ROM（实测 ColorOS）会整条忽略它——
     * 调用不报错、通知一条不掉；所以再按 key 逐条 cancel 一遍。
     * 常驻通知（音乐控制条、正在下载、充电提示）系统本来就禁止清，跳过它们。
     *
     * 清没清干净由 [clearableCount] 回读判断，界面据此决定要不要提醒用户自己下拉清。
     */
    override fun clearAll() {
        runCatching { cancelAllNotifications() }
        val current = runCatching { activeNotifications }.getOrNull().orEmpty()
        for (sbn in current) {
            if (isOngoing(sbn)) continue
            runCatching { cancelNotification(sbn.key) }
        }
    }

    /**
     * 打开通知对应的应用：先找当前通知栏里这条通知，优先发它自带的 contentIntent；
     * 没有 contentIntent（或已过期）就退回按包名启动。两者都不行返回 false。
     */
    override fun launchByKey(key: String): Boolean {
        val current = runCatching { activeNotifications }.getOrNull().orEmpty()
        val sbn = current.firstOrNull { keyOf(it) == key }
        val pending = sbn?.notification?.contentIntent
        if (pending != null) {
            val sent = runCatching {
                pending.send()
                true
            }.getOrDefault(false)
            if (sent) return true
        }
        // contentIntent 为空/发送失败：退回按包名拉起
        val packageName = key.substringBefore(':')
        return runCatching {
            val intent = packageManager.getLaunchIntentForPackage(packageName)
                ?: return false
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /** 还能被清掉的通知条数：常驻的不算，否则永远「清不干净」 */
    override fun clearableCount(): Int {
        val current = runCatching { activeNotifications }.getOrNull().orEmpty()
        return current.count { !isOngoing(it) }
    }

    private fun isOngoing(sbn: StatusBarNotification): Boolean =
        sbn.notification?.flags?.and(Notification.FLAG_ONGOING_EVENT) != 0

    /** 把一条状态栏通知翻译成界面用的模型；内容为空、常驻的都不收 */
    private fun postFromStatusBar(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        // 常驻通知（音乐控制条、正在下载之类）会一直占着列表顶部，直接跳过
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        // 群组汇总条（「微信：3 条新消息」）和它下面的每条消息会同时进来，
        // 不过滤的话同一件事在列表里出现两遍，老人会以为收到了两条
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        // 优先用 BIG_TEXT：展开样式里这里才是完整正文，
        // EXTRA_TEXT 常常是被折叠后的半句（「会议改到」后面就没了）
        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            )?.toString()?.trim().orEmpty()
        // 只有标题或只有正文都要收，两样都空的多半是纯图标通知，收进来也没内容可看
        if (title.isEmpty() && text.isEmpty()) return
        NotificationStore.post(
            RetroNotification(
                key = keyOf(sbn),
                app = appLabel(sbn.packageName),
                title = title.ifEmpty { text },
                text = if (title.isEmpty()) "" else text,
                timeMs = sbn.postTime
            )
        )
    }

    /**
     * 同一条通知的更新会带相同的「包名 + id + tag」，用这三段做键才能正确覆盖。
     * 只按包名加 id 会误并：同一个应用用一个 id 配不同 tag 发多条通知是常见写法。
     */
    private fun keyOf(sbn: StatusBarNotification): String =
        sbn.packageName + ":" + sbn.id + ":" + (sbn.tag ?: "")

    /** 包名换成应用名，取不到就退回包名，不能让列表出现空白 */
    private fun appLabel(packageName: String?): String {
        if (packageName.isNullOrEmpty()) return "系统"
        @Suppress("DEPRECATION")
        return runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)
    }
}
