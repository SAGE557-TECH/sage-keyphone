package com.sage.keyphone.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** 本地联系人增删改查。查询返回 Flow，数据库变更会自动推给界面刷新。 */
@Dao
interface LocalContactDao {

    @Query("SELECT * FROM local_contacts ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun observeAll(): Flow<List<LocalContact>>

    @Query("SELECT * FROM local_contacts ORDER BY name COLLATE NOCASE ASC, id ASC")
    suspend fun getAll(): List<LocalContact>

    /** 按号码子串或名字子串匹配，供拨号盘 / 写短信时反查姓名 */
    @Query(
        "SELECT * FROM local_contacts WHERE number LIKE '%' || :query || '%' " +
            "OR name LIKE '%' || :query || '%' ORDER BY id ASC LIMIT 1"
    )
    suspend fun findFirstByQuery(query: String): LocalContact?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(contact: LocalContact): Long

    @Update
    suspend fun update(contact: LocalContact)

    @Delete
    suspend fun delete(contact: LocalContact)

    @Query("DELETE FROM local_contacts")
    suspend fun clearAll()
}
