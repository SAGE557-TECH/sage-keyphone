package com.sage.keyphone.util

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * 电量读取。
 *
 * 用 ACTION_BATTERY_CHANGED 的粘性广播：registerReceiver 传 null 接收器时，
 * 系统直接把最近一次的电量广播交回来，不注册任何监听、不需要权限，也不会泄漏接收器。
 * 之前电池页写的是固定 78%，那是演示值，用户一眼就看出是假的。
 */
object BatteryStatus {

    /** 未知时 level 为 -1：精简 ROM 或刚开机时可能读不到 */
    data class Status(val percent: Int, val charging: Boolean)

    fun read(context: Context): Status {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val state = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        // 「插着电源」就算充电中：老人看到的那根线才是他关心的东西。
        // 只看 STATUS 会漏掉两种机型——插着电但报 NOT_CHARGING 的，
        // 以及充到 100% 之后暂停涓流的（那时 STATUS 可能回到 DISCHARGING）
        val charging = plugged != 0 ||
            state == BatteryManager.BATTERY_STATUS_CHARGING ||
            state == BatteryManager.BATTERY_STATUS_FULL
        return Status(percent, charging)
    }
}
