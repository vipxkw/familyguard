package com.family.guard.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRuleDao {
    @Query("SELECT * FROM app_rules ORDER BY label COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    @Query("SELECT * FROM app_rules")
    suspend fun all(): List<AppRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AppRuleEntity>)

    @Query("DELETE FROM app_rules")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(items: List<AppRuleEntity>) {
        clear()
        upsertAll(items)
    }
}

@Dao
interface UsageDao {
    @Query("SELECT * FROM usage_logs WHERE date = :date ORDER BY minutes DESC")
    fun observeByDate(date: String): Flow<List<UsageEntity>>

    @Query("SELECT * FROM usage_logs WHERE date = :date ORDER BY minutes DESC")
    suspend fun byDate(date: String): List<UsageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<UsageEntity>)

    /** 某天的用量整体替换：不再上报的应用（如已排除的本应用自身）不能留着旧数据。 */
    @Query("DELETE FROM usage_logs WHERE date = :date")
    suspend fun deleteByDate(date: String)

    @Query("DELETE FROM usage_logs WHERE date < :before")
    suspend fun prune(before: String)
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events ORDER BY id DESC LIMIT 200")
    fun observeRecent(): Flow<List<EventEntity>>

    @Insert
    suspend fun insert(event: EventEntity)

    @Query("DELETE FROM events WHERE createdAt < :before")
    suspend fun prune(before: Long)
}
