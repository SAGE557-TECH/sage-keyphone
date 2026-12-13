package com.sage.keyphone.data

import kotlinx.coroutines.flow.Flow

/**
 * 本地联系人仓库：把 DAO 包一层，界面 / ViewModel 不直接碰 Room。
 * 所有方法都是 suspend 或 Flow，调用方负责切到 IO 线程（Flow 的收集在下游切换）。
 */
class LocalContactRepository(private val dao: LocalContactDao) {

    fun observeAll(): Flow<List<LocalContact>> = dao.observeAll()

    suspend fun all(): List<LocalContact> = dao.getAll()

    suspend fun findByNameOrNumber(query: String): LocalContact? = dao.findFirstByQuery(query)

    suspend fun add(name: String, number: String): Long =
        dao.insert(LocalContact(name = name.trim(), number = number.trim()))

    suspend fun update(contact: LocalContact) = dao.update(contact)

    suspend fun delete(contact: LocalContact) = dao.delete(contact)

    suspend fun clear() = dao.clearAll()
}
