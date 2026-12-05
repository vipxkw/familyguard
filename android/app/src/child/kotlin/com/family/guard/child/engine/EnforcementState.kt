package com.family.guard.child.engine

import android.content.Context

/**
 * 管控总闸的持久标记：家长点过「解除管控」之后置 true。
 *
 * 为什么用 SharedPreferences 而不是 DataStore：这个标记必须能在任何入口、任何线程上
 * **同步**读到 —— 开机广播、无障碍服务回调、常驻服务被系统重建、界面首帧。
 * DataStore 是挂起 API，等它读完，常驻服务可能已经把被冻结的应用又冻回去了，
 * 于是出现「明明点了退出，手机还是被管着」。
 */
object EnforcementState {

    private const val FILE = "guard_enforcement"
    private const val KEY_RELEASED = "released"

    fun released(context: Context): Boolean = prefs(context).getBoolean(KEY_RELEASED, false)

    fun setReleased(context: Context, released: Boolean) {
        prefs(context).edit().putBoolean(KEY_RELEASED, released).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
