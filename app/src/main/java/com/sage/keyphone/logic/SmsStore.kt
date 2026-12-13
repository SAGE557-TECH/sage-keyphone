package com.sage.keyphone.logic

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.core.content.ContextCompat

/**
 * 一条短信（收件箱）。
 * address 是号码，displayName 是这个号码在通讯录里的名字，查不到就为 null。
 */
data class SmsEntry(
    val id: Long,
    val address: String,
    val displayName: String?,
    val body: String,
    val dateMs: Long
) {
    /** 列表标题：优先显示联系人名，没有名字才显示号码 */
    val title: String
        get() = displayName ?: address.ifBlank { "未知号码" }
}

/**
 * 短信收件箱读取层。
 *
 * 只读收件箱，不发送、不写回、不碰短信数据库的其他表：
 * 发送真实短信必须成为系统默认短信应用，本应用不做这件事，
 * 因此只需要 READ_SMS 这一项权限，界面上也把「模拟发送」与「看短信」分得清清楚楚。
 */
object SmsStore {

    fun isGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * 读收件箱，最新的在前。
     * 任何异常（权限被撤、provider 忙、某些 ROM 抛 SecurityException）都收敛成空列表，
     * 界面显示「没有短信」总比闪退好。
     */
    fun read(context: Context): List<SmsEntry> = runCatching {
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            null,
            null,
            Telephony.Sms.DATE + " DESC"
        )?.use { cursor ->
            val out = ArrayList<SmsEntry>(cursor.count.coerceAtMost(128))
            // 同一个号码常常连着来好几条，名字只查一次
            val names = HashMap<String, String?>()
            while (cursor.moveToNext()) {
                val address = cursor.getString(1).orEmpty()
                if (!names.containsKey(address) && names.size < 200) {
                    names[address] = lookupName(context, address)
                }
                out.add(
                    SmsEntry(
                        id = cursor.getLong(0),
                        address = address,
                        displayName = names[address],
                        body = cursor.getString(2).orEmpty(),
                        dateMs = cursor.getLong(3)
                    )
                )
            }
            out
        }
    }.getOrNull() ?: emptyList()

    /** 号码反查通讯录；没给通讯录权限时这里会抛，按「没有名字」处理 */
    private fun lookupName(context: Context, number: String): String? {
        if (number.isBlank()) return null
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}
