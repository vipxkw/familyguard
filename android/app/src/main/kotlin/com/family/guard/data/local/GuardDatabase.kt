package com.family.guard.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [AppRuleEntity::class, UsageEntity::class, EventEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class GuardDatabase : RoomDatabase() {
    abstract fun ruleDao(): AppRuleDao
    abstract fun usageDao(): UsageDao
    abstract fun eventDao(): EventDao

    companion object {
        fun build(context: Context): GuardDatabase =
            Room.databaseBuilder(context.applicationContext, GuardDatabase::class.java, "guard.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
