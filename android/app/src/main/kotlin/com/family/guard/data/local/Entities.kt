package com.family.guard.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val dailyLimitMinutes: Int,
    val locked: Boolean,
)

@Entity(tableName = "usage_logs", primaryKeys = ["date", "packageName"])
data class UsageEntity(
    val date: String,
    val packageName: String,
    val label: String,
    val minutes: Int,
)

@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val packageName: String,
    val message: String,
    val createdAt: Long,
)
