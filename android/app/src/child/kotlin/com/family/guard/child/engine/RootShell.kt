package com.family.guard.child.engine

import java.util.concurrent.TimeUnit

/** 通过 su 执行系统命令，用于 Root 模式。命令带超时，避免阻塞守护线程。 */
object RootShell {

    fun isAvailable(): Boolean = run("id").contains("uid=0")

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
