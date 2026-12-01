package com.salamat.messenger

import org.json.JSONObject

data class User(
    val id: String,
    val name: String,
    val username: String,
    val email: String? = null,
    val avatar: String? = null,
    val online: Boolean = false,
    val lastSeenMs: Long = 0L
) {
    val handle: String get() = "@$username"
    val firstName: String get() = name.trim().split(" ").firstOrNull().orEmpty().ifBlank { username }

    companion object {
        fun fromJson(json: JSONObject): User = User(
            id = json.optString("id"),
            name = json.optString("name").ifBlank { json.optString("username") },
            username = json.optString("username"),
            email = json.optString("email").takeIf { it.isNotBlank() },
            avatar = json.optString("avatar").takeIf { it.isNotBlank() && !json.isNull("avatar") },
            online = json.optBoolean("online", false),
            lastSeenMs = json.optLong("lastSeenMs", 0L)
        )
    }
}

data class Message(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val text: String,
    val image: String? = null,
    val createdAtMs: Long,
    val readAtMs: Long = 0L,
    val pending: Boolean = false,
    val failed: Boolean = false,
    val editedAtMs: Long = 0L,
    val deleted: Boolean = false,
    val deletedAtMs: Long = 0L
) {
    val edited: Boolean get() = editedAtMs > 0L
    companion object {
        fun fromJson(json: JSONObject): Message = Message(
            id = json.optString("id"),
            conversationId = json.optString("conversationId"),
            senderId = json.optString("senderId"),
            text = json.optString("text"),
            image = json.optString("image").takeIf { it.isNotBlank() && !json.isNull("image") },
            createdAtMs = json.optLong("createdAtMs", System.currentTimeMillis()),
            readAtMs = json.optLong("readAtMs", 0L),
            editedAtMs = json.optLong("editedAtMs", 0L),
            deleted = json.optBoolean("deleted", false),
            deletedAtMs = json.optLong("deletedAtMs", 0L)
        )
    }
}

data class Conversation(
    val id: String,
    val user: User,
    val lastMessage: Message? = null,
    val lastMessageAtMs: Long = 0L,
    val unread: Int = 0
) {
    companion object {
        fun fromJson(json: JSONObject): Conversation? {
            val userJson = json.optJSONObject("user") ?: return null
            return Conversation(
                id = json.optString("id"),
                user = User.fromJson(userJson),
                lastMessage = json.optJSONObject("lastMessage")?.let { Message.fromJson(it) },
                lastMessageAtMs = json.optLong("lastMessageAtMs", 0L),
                unread = json.optInt("unread", 0)
            )
        }
    }
}
