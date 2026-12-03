package com.family.guard.child.service

import com.family.guard.data.remote.NetworkModule
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * 长连接通道：家长下发指令后，服务端立刻推 {"type":"sync"}，
 * 孩子端收到后立即拉取策略/指令，锁屏延迟从 60s 轮询降到 1s 内。
 * 连接断开不影响管控：GuardService 仍会按 60s 轮询兜底。
 */
object CommandSocket {

    @Volatile
    private var socket: WebSocket? = null

    fun ensure(serverUrl: String, token: String, onSync: () -> Unit) {
        if (socket != null || token.isBlank() || serverUrl.isBlank()) return
        val request = Request.Builder()
            .url(buildUrl(serverUrl))
            .header("Authorization", "Bearer $token")
            .build()
        socket = NetworkModule.client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = Unit

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("sync")) onSync()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socket = null
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socket = null
            }
        })
    }

    fun close() {
        runCatching { socket?.close(1000, null) }
        socket = null
    }

    private fun buildUrl(base: String): String {
        val trimmed = base.trim().trimEnd('/')
        val ws = when {
            trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://")
            trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://")
            else -> "ws://$trimmed"
        }
        return "$ws/api/child/ws"
    }
}
