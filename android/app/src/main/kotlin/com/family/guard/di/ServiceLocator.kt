package com.family.guard.di

import android.content.Context
import com.family.guard.data.local.GuardDatabase
import com.family.guard.data.local.PolicyStore
import com.family.guard.data.remote.NetworkModule
import com.family.guard.data.repository.GuardRepository
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 轻量 ServiceLocator。项目规模小（两个 flavor 共享一套数据层），
 * 用 Hilt 会引入额外编译期开销，因此采用手动依赖注入，见 README「依赖注入」一节。
 */
object ServiceLocator {

    @Volatile
    private var initialized = false

    lateinit var repository: GuardRepository
        private set

    lateinit var policyStore: PolicyStore
        private set

    lateinit var database: GuardDatabase
        private set

    val lastError = MutableStateFlow<String?>(null)

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val app = context.applicationContext
            policyStore = PolicyStore(app)
            database = GuardDatabase.build(app)
            repository = GuardRepository(NetworkModule.api, database, policyStore)
            initialized = true
        }
    }
}
