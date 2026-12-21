package com.sage.keyphone.logic

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 记事本仓库。
 *
 * 用 SharedPreferences + org.json 落地，和通话记录同一套做法：
 * 不申请任何存储权限，数据随应用卸载一起消失，这是本应用的明确取舍。
 */
class NoteRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 全部笔记，最新在前 */
    fun getAll(): List<Note> = parse(prefs.getString(KEY_NOTES, null))

    /** 新增一条并立即落盘，返回落盘后的列表（最新在前，最多 MAX_NOTES 条） */
    fun add(note: Note): List<Note> {
        val merged = ArrayList<Note>(getAll())
        merged.add(0, note)
        val trimmed = if (merged.size > MAX_NOTES) {
            ArrayList(merged.subList(0, MAX_NOTES))
        } else {
            merged
        }
        persist(trimmed)
        return trimmed
    }

    /** 按时间戳删除一条，返回删除后的列表 */
    fun delete(timestamp: Long): List<Note> {
        val remain = getAll().filterNot { it.timestamp == timestamp }
        persist(remain)
        return remain
    }

    /** 清空全部笔记 */
    fun clear() {
        prefs.edit().remove(KEY_NOTES).apply()
    }

    /** 用备份内容整体替换（v1.3.8 导入）：去空条、去重时间戳、按时间倒序、截到上限 */
    fun replaceAll(notes: List<Note>) {
        val cleaned = notes
            .filter { it.content.isNotBlank() }
            .distinctBy { it.timestamp }
            .sortedByDescending { it.timestamp }
            .take(MAX_NOTES)
        persist(cleaned)
    }

    private fun persist(notes: List<Note>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject()
                    .put(FIELD_CONTENT, note.content)
                    .put(FIELD_TIMESTAMP, note.timestamp)
            )
        }
        prefs.edit().putString(KEY_NOTES, array.toString()).apply()
    }

    /** 解析失败时返回空列表，不让列表页崩在脏数据上 */
    private fun parse(raw: String?): List<Note> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<Note>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val content = item.optString(FIELD_CONTENT)
                if (content.isEmpty()) continue
                result.add(Note(content, item.optLong(FIELD_TIMESTAMP)))
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val PREF_NAME = "retrophone_notes"
        const val KEY_NOTES = "notes"
        const val FIELD_CONTENT = "content"
        const val FIELD_TIMESTAMP = "timestamp"
    }
}
