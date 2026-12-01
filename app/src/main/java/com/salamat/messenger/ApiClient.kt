package com.salamat.messenger

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

interface ApiCallback {
    fun onSuccess(body: JSONObject)
    fun onError(message: String, code: Int)
}

/**
 * Small OkHttp wrapper for the Salamat REST API.
 * Every callback is delivered on the main thread.
 */
object ApiClient {

    private val handler = Handler(Looper.getMainLooper())
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun session(): Session = SalamatApp.instance.session

    fun baseUrl(): String = session().serverUrl.trimEnd('/')

    fun absolute(path: String?): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return baseUrl() + if (path.startsWith("/")) path else "/$path"
    }

    /* ------------------------------------------------------------ */
    /* Auth                                                         */
    /* ------------------------------------------------------------ */

    fun register(name: String, username: String, email: String, password: String, callback: ApiCallback) {
        val body = JSONObject()
            .put("name", name)
            .put("username", username)
            .put("email", email)
            .put("password", password)
        request("POST", "/api/auth/register", body, null, callback)
    }

    fun login(identifier: String, password: String, callback: ApiCallback) {
        val body = JSONObject()
            .put("identifier", identifier)
            .put("password", password)
        request("POST", "/api/auth/login", body, null, callback)
    }

    fun me(callback: ApiCallback) = request("GET", "/api/me", null, null, callback)

    fun updateName(name: String, callback: ApiCallback) {
        request("PATCH", "/api/me", JSONObject().put("name", name), null, callback)
    }

    fun uploadAvatar(file: File, callback: ApiCallback) {
        request("POST", "/api/me/avatar", null, file, callback)
    }

    /* ------------------------------------------------------------ */
    /* People                                                       */
    /* ------------------------------------------------------------ */

    fun search(query: String, callback: ApiCallback) {
        val encoded = URLEncoder.encode(query, "UTF-8")
        request("GET", "/api/users/search?q=$encoded", null, null, callback)
    }

    /* ------------------------------------------------------------ */
    /* Conversations                                                */
    /* ------------------------------------------------------------ */

    fun conversations(callback: ApiCallback) =
        request("GET", "/api/conversations", null, null, callback)

    fun openConversation(userId: String, callback: ApiCallback) {
        request("POST", "/api/conversations", JSONObject().put("userId", userId), null, callback)
    }

    fun messages(conversationId: String, callback: ApiCallback) =
        request("GET", "/api/conversations/${encode(conversationId)}/messages", null, null, callback)

    fun sendMessage(
        conversationId: String,
        text: String,
        image: String?,
        callback: ApiCallback
    ) {
        val body = JSONObject().put("text", text)
        if (!image.isNullOrBlank()) body.put("image", image)
        request("POST", "/api/conversations/${encode(conversationId)}/messages", body, null, callback)
    }

    /** Edit own message within the edit window. */
    fun editMessage(conversationId: String, messageId: String, text: String, callback: ApiCallback) {
        request(
            "PATCH",
            "/api/conversations/${encode(conversationId)}/messages/${encode(messageId)}",
            JSONObject().put("text", text),
            null,
            callback
        )
    }

    /** Delete a message. scope = "me" (hide for me) or "everyone" (delete for all). */
    fun deleteMessage(conversationId: String, messageId: String, scope: String, callback: ApiCallback? = null) {
        val safeScope = if (scope == "everyone") "everyone" else "me"
        request(
            "DELETE",
            "/api/conversations/${encode(conversationId)}/messages/${encode(messageId)}?scope=$safeScope",
            null,
            null,
            callback
        )
    }

    fun markRead(conversationId: String, callback: ApiCallback? = null) {
        request("POST", "/api/conversations/${encode(conversationId)}/read", JSONObject(), null, callback)
    }

    fun uploadImage(file: File, callback: ApiCallback) {
        request("POST", "/api/upload", null, file, callback)
    }

    /* ------------------------------------------------------------ */
    /* Parsing                                                      */
    /* ------------------------------------------------------------ */

    fun parseUsers(body: JSONObject): List<User> {
        val array = body.optJSONArray("users") ?: JSONArray()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { User.fromJson(it) }
        }
    }

    fun parseConversations(body: JSONObject): List<Conversation> {
        val array = body.optJSONArray("conversations") ?: JSONArray()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { Conversation.fromJson(it) }
        }
    }

    fun parseMessages(body: JSONObject): List<Message> {
        val array = body.optJSONArray("messages") ?: JSONArray()
        return (0 until array.length()).map { index ->
            Message.fromJson(array.optJSONObject(index) ?: JSONObject())
        }
    }

    /* ------------------------------------------------------------ */
    /* Internals                                                    */
    /* ------------------------------------------------------------ */

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun request(
        method: String,
        path: String,
        json: JSONObject?,
        file: File?,
        callback: ApiCallback?
    ) {
        val builder = Request.Builder()
            .url(baseUrl() + path)
            .header("Accept", "application/json")

        val token = session().token
        if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")

        val requestBody: RequestBody? = when {
            file != null -> MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", file.name, file.asRequestBody(mimeOf(file)))
                .build()

            json != null -> json.toString().toRequestBody(jsonMedia)

            method == "POST" || method == "PATCH" || method == "PUT" ->
                ByteArray(0).toRequestBody(jsonMedia)

            else -> null
        }

        builder.method(method, requestBody)

        client.newCall(builder.build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                android.util.Log.e("Salamat", "HTTP failed: ${call.request().method} ${call.request().url}", e)
                deliver(callback, null, SalamatApp.instance.getString(R.string.network_error), 0)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { result ->
                    val raw = result.body?.string().orEmpty()
                    val parsed = try {
                        if (raw.isBlank()) JSONObject() else JSONObject(raw)
                    } catch (_: Exception) {
                        JSONObject()
                    }
                    if (result.isSuccessful) {
                        deliver(callback, parsed, null, result.code)
                    } else {
                        val message = parsed.optString("error").ifBlank {
                            "Request failed (${result.code})"
                        }
                        deliver(callback, null, message, result.code)
                    }
                }
            }
        })
    }

    private fun deliver(callback: ApiCallback?, body: JSONObject?, error: String?, code: Int) {
        if (callback == null) return
        handler.post {
            if (error == null) callback.onSuccess(body ?: JSONObject())
            else callback.onError(error, code)
        }
    }

    private fun mimeOf(file: File): MediaType {
        val extension = file.extension.lowercase()
        return when (extension) {
            "png" -> "image/png".toMediaType()
            "webp" -> "image/webp".toMediaType()
            "gif" -> "image/gif".toMediaType()
            else -> "image/jpeg".toMediaType()
        }
    }
}
