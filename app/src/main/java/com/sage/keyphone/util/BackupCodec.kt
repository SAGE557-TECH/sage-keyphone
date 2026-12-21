package com.sage.keyphone.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * 数据备份 / 恢复（v1.3.8）。
 *
 * 一个 JSON 文件装下应用自己的全部文字数据：记事本、本地联系人、常用联系人、通话记录、
 * 桌面九宫格、常用应用置顶、设置项、被删快捷方式黑名单。
 * **不含**照片 / 录音 / 壁纸图片等二进制文件，也不含系统联系人、系统短信（那些属于系统数据库，本应用不持有）。
 *
 * 格式带 `format` 魔法串与 `version` 版本号：不是本应用的备份、或更新版本写的备份，
 * 一律在 [decode] 返回 null，导入前就拒绝，不会把现有数据改坏。
 */

data class BackupNote(val content: String, val timestamp: Long)
data class BackupContact(val name: String, val number: String)
data class BackupQuickContact(val slot: Int, val name: String, val number: String)
data class BackupCall(val number: String, val timestamp: Long, val type: String)
data class BackupSlot(
    val index: Int,
    val kind: String,
    val packageName: String,
    val label: String,
    val intentUri: String = "",
    val shortcutId: String = "",
    val iconFile: String = ""
)

data class BackupData(
    val notes: List<BackupNote> = emptyList(),
    val contacts: List<BackupContact> = emptyList(),
    val quickContacts: List<BackupQuickContact> = emptyList(),
    val callHistory: List<BackupCall> = emptyList(),
    val desktop: List<BackupSlot> = emptyList(),
    val pinnedApps: List<String> = emptyList(),
    val settings: Map<String, Any> = emptyMap(),
    val shortcutIgnored: List<String> = emptyList()
)

object BackupCodec {

    const val FORMAT = "sage-keyphone-backup"
    const val VERSION = 1

    /** 读取上限：正常备份只有几十 KB，超 2MB 的肯定不是本应用的备份 */
    const val MAX_TEXT_LENGTH = 2 * 1024 * 1024

    fun encode(
        data: BackupData,
        appVersion: String,
        exportedAt: Long = System.currentTimeMillis()
    ): String {
        val settings = JSONObject()
        data.settings.forEach { (key, value) ->
            // 只写 JSON 能无损表达的基本类型；其他类型（如 Set）跳过
            when (value) {
                is Boolean, is Int, is Long, is Double, is String -> settings.put(key, value)
                is Float -> settings.put(key, value.toDouble())
            }
        }
        val body = JSONObject()
            .put("notes", JSONArray().apply {
                data.notes.forEach {
                    put(JSONObject().put("content", it.content).put("timestamp", it.timestamp))
                }
            })
            .put("localContacts", JSONArray().apply {
                data.contacts.forEach {
                    put(JSONObject().put("name", it.name).put("number", it.number))
                }
            })
            .put("quickContacts", JSONArray().apply {
                data.quickContacts.forEach {
                    put(
                        JSONObject()
                            .put("slot", it.slot)
                            .put("name", it.name)
                            .put("number", it.number)
                    )
                }
            })
            .put("callHistory", JSONArray().apply {
                data.callHistory.forEach {
                    put(
                        JSONObject()
                            .put("number", it.number)
                            .put("timestamp", it.timestamp)
                            .put("type", it.type)
                    )
                }
            })
            .put("desktop", JSONArray().apply {
                data.desktop.forEach {
                    put(
                        JSONObject()
                            .put("index", it.index)
                            .put("kind", it.kind)
                            .put("packageName", it.packageName)
                            .put("label", it.label)
                            .put("intentUri", it.intentUri)
                            .put("shortcutId", it.shortcutId)
                            .put("iconFile", it.iconFile)
                    )
                }
            })
            .put("pinnedApps", JSONArray(data.pinnedApps))
            .put("shortcutIgnored", JSONArray(data.shortcutIgnored))
            .put("settings", settings)

        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("appVersion", appVersion)
            .put("exportedAt", exportedAt)
            .put("data", body)
            .toString(2)
    }

    /**
     * 解析备份文件。不是本应用备份 / 版本不认识 / JSON 坏了 → 返回 null。
     * 单项字段缺失按空处理，不会因为少一个可选字段整份拒绝（向前兼容）。
     */
    fun decode(text: String): BackupData? {
        if (text.length > MAX_TEXT_LENGTH) return null
        return try {
            val root = JSONObject(text)
            if (root.optString("format") != FORMAT) return null
            if (root.optInt("version", 0) != VERSION) return null
            val data = root.optJSONObject("data") ?: return null

            val notes = ArrayList<BackupNote>()
            data.optJSONArray("notes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val content = o.optString("content")
                    if (content.isBlank()) continue
                    notes.add(BackupNote(content, o.optLong("timestamp")))
                }
            }
            val contacts = ArrayList<BackupContact>()
            data.optJSONArray("localContacts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    val number = o.optString("number").trim()
                    if (name.isEmpty() || number.isEmpty()) continue
                    contacts.add(BackupContact(name, number))
                }
            }
            val quick = ArrayList<BackupQuickContact>()
            data.optJSONArray("quickContacts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val slot = o.optInt("slot", 0)
                    val number = o.optString("number").trim()
                    if (slot !in 1..QuickContacts.SLOTS || number.isEmpty()) continue
                    quick.add(BackupQuickContact(slot, o.optString("name"), number))
                }
            }
            val calls = ArrayList<BackupCall>()
            data.optJSONArray("callHistory")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val number = o.optString("number").trim()
                    if (number.isEmpty()) continue
                    calls.add(
                        BackupCall(
                            number,
                            o.optLong("timestamp"),
                            o.optString("type").ifEmpty { "已发起拨号" }
                        )
                    )
                }
            }
            val desktop = ArrayList<BackupSlot>()
            data.optJSONArray("desktop")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val index = o.optInt("index", -1)
                    val pkg = o.optString("packageName")
                    if (index !in 0 until DesktopStore.SIZE || pkg.isEmpty()) continue
                    val kind = if (o.optString("kind") == DesktopSlot.KIND_SHORTCUT) {
                        DesktopSlot.KIND_SHORTCUT
                    } else {
                        DesktopSlot.KIND_APP
                    }
                    desktop.add(
                        BackupSlot(
                            index = index,
                            kind = kind,
                            packageName = pkg,
                            label = o.optString("label"),
                            intentUri = o.optString("intentUri"),
                            shortcutId = o.optString("shortcutId"),
                            iconFile = o.optString("iconFile")
                        )
                    )
                }
            }
            val pinned = ArrayList<String>()
            data.optJSONArray("pinnedApps")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) pinned.add(pkg)
                }
            }
            val ignored = ArrayList<String>()
            data.optJSONArray("shortcutIgnored")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val key = arr.optString(i)
                    if (key.isNotEmpty()) ignored.add(key)
                }
            }
            val settings = LinkedHashMap<String, Any>()
            data.optJSONObject("settings")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    when (val v = obj.opt(key)) {
                        is Boolean, is Int, is Long, is Double, is String -> settings[key] = v
                        is Float -> settings[key] = v.toDouble()
                    }
                }
            }

            BackupData(
                notes = notes,
                contacts = contacts,
                quickContacts = quick,
                callHistory = calls,
                desktop = desktop,
                pinnedApps = pinned,
                settings = settings,
                shortcutIgnored = ignored
            )
        } catch (e: Exception) {
            null
        }
    }
}
