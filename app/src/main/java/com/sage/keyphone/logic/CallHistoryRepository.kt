package com.sage.keyphone.logic

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本机通话记录仓库。
 *
 * 刻意不申请 READ_CALL_LOG、不查询系统 CallLog：
 * 系统通话记录属于敏感权限，这里只保存「本应用发起过拨号」这一事实，
 * 用 SharedPreferences + JSON 落地，杀进程重启后仍在。
 */
class CallHistoryRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 读取全部记录，已按最新在前排序 */
    fun load(): List<CallRecord> = parse(prefs.getString(KEY_RECORDS, null))

    /**
     * 新增一条记录并立即落盘，返回落盘后的列表（最新在前，最多 MAX_CALL_RECORDS 条）。
     * 调用方负责放到 IO 线程执行。
     */
    fun add(record: CallRecord): List<CallRecord> {
        val merged = ArrayList<CallRecord>(load())
        merged.add(0, record)
        val trimmed = if (merged.size > MAX_CALL_RECORDS) {
            ArrayList(merged.subList(0, MAX_CALL_RECORDS))
        } else {
            merged
        }
        prefs.edit().putString(KEY_RECORDS, serialize(trimmed)).apply()
        return trimmed
    }

    /** 清空全部记录，调用方负责放到 IO 线程执行 */
    fun clear() {
        prefs.edit().remove(KEY_RECORDS).apply()
    }

    /** 用备份内容整体替换（v1.3.8 导入）：去空号、去重、按时间倒序、截到上限 */
    fun replaceAll(records: List<CallRecord>) {
        val cleaned = records
            .filter { it.number.isNotBlank() }
            .distinctBy { it.number + "|" + it.timestamp + "|" + it.type }
            .sortedByDescending { it.timestamp }
            .take(MAX_CALL_RECORDS)
        prefs.edit().putString(KEY_RECORDS, serialize(cleaned)).apply()
    }

    private fun serialize(records: List<CallRecord>): String {
        val array = JSONArray()
        records.forEach { record ->
            array.put(
                JSONObject()
                    .put(FIELD_NUMBER, record.number)
                    .put(FIELD_TIMESTAMP, record.timestamp)
                    .put(FIELD_TYPE, record.type)
            )
        }
        return array.toString()
    }

    /** 解析失败（历史脏数据、格式升级）时返回空列表，绝不让列表页崩在反序列化上 */
    private fun parse(raw: String?): List<CallRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<CallRecord>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val number = item.optString(FIELD_NUMBER).trim()
                if (number.isEmpty()) continue
                val type = item.optString(FIELD_TYPE).trim().ifEmpty { CALL_TYPE_DIALED }
                result.add(CallRecord(number, item.optLong(FIELD_TIMESTAMP), type))
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val PREF_NAME = "retrophone_call_history"
        const val KEY_RECORDS = "records"
        const val FIELD_NUMBER = "number"
        const val FIELD_TIMESTAMP = "timestamp"
        const val FIELD_TYPE = "type"
    }
}
