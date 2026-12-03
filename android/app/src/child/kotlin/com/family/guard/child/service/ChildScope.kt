package com.family.guard.child.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 被控端共享的应用级作用域，用于上报事件等「发射后不管」的任务。 */
object ChildScope {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
