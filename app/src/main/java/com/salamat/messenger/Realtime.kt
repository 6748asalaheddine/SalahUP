package com.salamat.messenger

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit

/**
 * One shared WebSocket connection for messages, typing, presence and read receipts.
 */
object Realtime {

    interface Listener {
        fun onMessage(message: Message, conversation: Conversation?) {}
        fun onConversation(conversation: Conversation) {}
        fun onPresence(userId: String, online: Boolean) {}
        fun onTyping(conversationId: String, userId: String, typing: Boolean) {}
        fun onRead(conversationId: String, readAtMs: Long) {}
        fun onMessageEdit(message: Message) {}
        fun onMessageDelete(conversationId: String, messageId: String, scope: String) {}
        fun onConnected(connected: Boolean) {}
    }

    private val listeners = CopyOnWriteArraySet<Listener>()
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null
    private var shouldRun = false
    private var connecting = false
    private var attempts = 0
    private val reconnect = Runnable { open() }

    var isConnected: Boolean = false
        private set

    fun addListener(listener: Listener) {
        listeners.add(listener)
        if (isConnected) listener.onConnected(true)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun connect() {
        val token = SalamatApp.instance.session.token
        if (token.isBlank()) return
        shouldRun = true
        if (isConnected || connecting || socket != null) return
        open()
    }

    fun disconnect() {
        shouldRun = false
        attempts = 0
        handler.removeCallbacks(reconnect)
        connecting = false
        isConnected = false
        val current = socket
        socket = null
        current?.close(1000, "Goodbye")
    }

    fun sendTyping(conversationId: String, typing: Boolean) {
        val current = socket ?: return
        if (!isConnected) return
        val payload = JSONObject()
            .put("type", "typing")
            .put("conversationId", conversationId)
            .put("typing", typing)
        current.send(payload.toString())
    }

    private fun open() {
        if (!shouldRun || connecting || isConnected) return
        val session = SalamatApp.instance.session
        if (session.token.isBlank()) {
            shouldRun = false
            return
        }

        val wsBase = session.serverUrl
            .trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val token = try {
            URLEncoder.encode(session.token, "UTF-8")
        } catch (_: Exception) {
            return
        }
        val request = Request.Builder().url("$wsBase/ws?token=$token").build()
        connecting = true

        client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connecting = false
                attempts = 0
                socket = webSocket
                isConnected = true
                dispatch { it.onConnected(true) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parse(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleDrop(code)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                handleDrop(response?.code ?: 0)
            }
        })
    }

    private fun handleDrop(code: Int) {
        connecting = false
        isConnected = false
        socket = null
        dispatch { it.onConnected(false) }
        if (code == 4001 || code == 401) {
            shouldRun = false
            return
        }
        if (!shouldRun) return
        attempts = (attempts + 1).coerceAtMost(5)
        val delay = (1000L shl (attempts - 1)).coerceAtMost(20_000L)
        handler.removeCallbacks(reconnect)
        handler.postDelayed(reconnect, delay)
    }

    private fun parse(text: String) {
        val json = try {
            JSONObject(text)
        } catch (_: Exception) {
            return
        }

        when (json.optString("type")) {
            "message" -> {
                val messageJson = json.optJSONObject("message") ?: return
                val message = Message.fromJson(messageJson)
                val conversation = json.optJSONObject("conversation")?.let { Conversation.fromJson(it) }
                handler.post { listeners.forEach { it.onMessage(message, conversation) } }
            }

            "conversation" -> {
                val conversation = json.optJSONObject("conversation")?.let { Conversation.fromJson(it) }
                    ?: return
                handler.post { listeners.forEach { it.onConversation(conversation) } }
            }

            "presence" -> {
                val userId = json.optString("userId")
                val online = json.optBoolean("online")
                if (userId.isBlank()) return
                handler.post { listeners.forEach { it.onPresence(userId, online) } }
            }

            "typing" -> {
                val conversationId = json.optString("conversationId")
                val userId = json.optString("userId")
                val typing = json.optBoolean("typing")
                if (conversationId.isBlank() || userId.isBlank()) return
                handler.post {
                    listeners.forEach { it.onTyping(conversationId, userId, typing) }
                }
            }

            "read" -> {
                val conversationId = json.optString("conversationId")
                val readAtMs = json.optLong("readAtMs", System.currentTimeMillis())
                if (conversationId.isBlank()) return
                handler.post { listeners.forEach { it.onRead(conversationId, readAtMs) } }
            }

            "message_edit" -> {
                val messageJson = json.optJSONObject("message") ?: return
                val message = Message.fromJson(messageJson)
                handler.post { listeners.forEach { it.onMessageEdit(message) } }
            }

            "message_delete" -> {
                val conversationId = json.optString("conversationId")
                val messageId = json.optString("messageId")
                val scope = json.optString("scope")
                if (conversationId.isBlank() || messageId.isBlank()) return
                handler.post { listeners.forEach { it.onMessageDelete(conversationId, messageId, scope) } }
            }
        }
    }

    private fun dispatch(block: (Listener) -> Unit) {
        handler.post { listeners.forEach(block) }
    }
}
