package com.family.guard.child.engine

import com.family.guard.data.local.PolicyStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 管控密码的防试探：输错 5 次冻结 1 分钟，之后再错一次翻倍（10、20、40 分钟…），输对即清零。
 *
 * 状态落在 PolicyStore：孩子把拦截页划掉、或进程被系统杀掉重来，冻结都要继续算，
 * 否则「划掉重开」就能无限试。冻结上限 24 小时，防止翻倍到离谱的数字。
 */
object PinLockout {

    const val FREE_AFTER = 5
    private const val MAX_MINUTES = 24 * 60L

    private var fails = 0
    private var lockouts = 0

    private val _lockedUntil = MutableStateFlow(0L)
    val lockedUntil: StateFlow<Long> = _lockedUntil

    fun isLocked(): Boolean = _lockedUntil.value > System.currentTimeMillis()

    /** 第 n 轮冻结的分钟数：1、10、20、40… */
    fun minutesFor(round: Int): Long {
        var minutes = 1L
        repeat((round - 1).coerceAtLeast(0)) {
            minutes = if (minutes == 1L) 10L else (minutes * 2).coerceAtMost(MAX_MINUTES)
        }
        return minutes
    }

    /** 记一次输错。返回冻结截止时间，0 表示这次没触发冻结。 */
    suspend fun onWrong(store: PolicyStore): Long {
        fails++
        val trigger = if (lockouts == 0) fails >= FREE_AFTER else true
        if (trigger) {
            lockouts++
            _lockedUntil.value = System.currentTimeMillis() + minutesFor(lockouts) * 60_000L
        }
        store.savePinLock(fails, lockouts, _lockedUntil.value)
        return _lockedUntil.value
    }

    suspend fun reset(store: PolicyStore) {
        fails = 0
        lockouts = 0
        _lockedUntil.value = 0L
        store.savePinLock(0, 0, 0L)
    }

    /** 进程启动后从本地恢复（冻结可能还在计时）。 */
    suspend fun restore(store: PolicyStore) {
        val (f, l, until) = store.pinLock()
        fails = f
        lockouts = l
        _lockedUntil.value = until
    }
}
