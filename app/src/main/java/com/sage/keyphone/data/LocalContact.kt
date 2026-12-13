package com.sage.keyphone.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 本地通讯录联系人。
 *
 * 与系统联系人并存：系统联系人只读、来自 ContactsContract；
 * 本表负责本应用内新增 / 编辑 / 删除的联系人，两块数据在界面层合并展示。
 */
@Entity(tableName = "local_contacts")
data class LocalContact(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "number")
    val number: String
)
