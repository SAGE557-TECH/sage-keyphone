package com.sage.keyphone.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 本地数据库。当前只有联系人一张表，后续笔记 / 历史迁入时在这里加 entity 并提升 version。
 * 单例持有，避免每次打开界面重建连接。
 */
@Database(entities = [LocalContact::class], version = 1, exportSchema = false)
abstract class SageDatabase : RoomDatabase() {

    abstract fun localContactDao(): LocalContactDao

    companion object {
        @Volatile
        private var INSTANCE: SageDatabase? = null

        fun get(context: Context): SageDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                SageDatabase::class.java,
                "sage.db"
            ).build().also { INSTANCE = it }
        }
    }
}
