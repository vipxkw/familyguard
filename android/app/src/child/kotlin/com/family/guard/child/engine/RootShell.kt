package com.family.guard.child.engine

import java.util.concurrent.TimeUnit

/**
 * 通过 su 执行系统命令，用于 Root 模式。命令带超时，避免阻塞守护线程。
 *
 * 注意：`su -c id` 会弹出 root 授权框。这个探测**只能**由用户点「去授权」时触发，
 * 绝不能在启动流程里自动执行，否则一打开应用就弹授权、把人吓一跳。
 * 因此这里维护一份缓存，自动判断一律走 [cachedAvailable]。
 */
object RootShell {

    @Volatile
    private var cached: Boolean = false

    @Volatile
    private var probed: Boolean = false

    /** 已经探测过（无论结果），用于界面区分「未授权」和「还没申请过」。 */
    fun hasProbed(): Boolean = probed

    /** 不触发 su 的查询，供引擎选择、状态展示使用。 */
    fun cachedAvailable(): Boolean = cached

    fun setCached(value: Boolean) {
        cached = value
        if (value) probed = true
    }

    /** 会弹 root 授权框，只在用户明确点「去授权」时调用。 */
    fun probe(): Boolean {
        val ok = run("id").contains("uid=0")
        cached = ok
        probed = true
        return ok
    }

    /** 保留旧语义：已缓存就直接返回，未缓存才探测（调用方需确认这是在用户操作路径上）。 */
    fun isAvailable(): Boolean = if (probed) cached else probe()

    fun run(command: String): String {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroy()
            }
            output
        } catch (t: Throwable) {
            ""
        }
    }

    fun exec(command: String): Boolean {
        return try {
            val process = ProcessBuilder("su", "-c", command).start()
            process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0
        } catch (t: Throwable) {
            false
        }
    }
}
