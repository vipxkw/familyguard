package com.family.guard.child.service

import android.os.Handler
import android.os.Looper
import com.family.guard.data.remote.NetworkModule
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * 长连接通道：家长下发指令后，服务端立刻推 {"type":"sync"}，
 * 孩子端收到后立即拉取策略/指令，锁屏延迟从 60s 轮询降到 1s 内。
 * 连接断开不影响管控：GuardService 仍会按 60s 轮询兜底。
 */
object CommandSocket {

    @Volatile
    private var socket: WebSocket? = null

    /** 最近一次连接参数，断线后据此自动重连。 */
    @Volatile
    private var lastServerUrl: String = ""
    @Volatile
    private var lastToken: String = ""
    @Volatile
    private var lastOnSync: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    /**
     * 专用客户端：每 30 秒发一次 ping。
     * 没有 ping 时，NAT / 代理悄悄掉线后应用端毫无察觉，要等到下次读写失败才知道，
     * 表现就是「明明在线却收不到指令」。
     */
    private val wsClient by lazy {
        NetworkModule.client.newBuilder().pingInterval(30, TimeUnit.SECONDS).build()
    }

    fun ensure(serverUrl: String, token: String, onSync: () -> Unit) {
        if (token.isBlank() || serverUrl.isBlank()) return
        lastServerUrl = serverUrl
        lastToken = token
        lastOnSync = onSync
        if (socket != null) return
        val request = Request.Builder()
            .url(buildUrl(serverUrl))
            .header("Authorization", "Bearer $token")
            .build()
        socket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = Unit

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("sync")) lastOnSync?.invoke()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socket = null
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socket = null
                scheduleReconnect()
            }
        })
    }

    /** 断线 5 秒后重连（原来要等守护循环 30 秒一次的检查）。解除管控时 close() 会清掉参数，不再重连。 */
    private fun scheduleReconnect() {
        main.postDelayed({
            val url = lastServerUrl
            val token = lastToken
            if (url.isNotBlank() && token.isNotBlank() && socket == null) {
                runCatching { ensure(url, token, lastOnSync ?: {}) }
            }
        }, RECONNECT_DELAY_MS)
    }

    fun close() {
        lastServerUrl = ""
        lastToken = ""
        lastOnSync = null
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

    private const val RECONNECT_DELAY_MS = 5_000L
}
