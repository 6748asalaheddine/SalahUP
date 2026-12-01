package com.salamat.messenger

import android.content.Context
import android.content.SharedPreferences

/**
 * Local account + server preferences.
 * The session token keeps the user signed in between launches.
 */
class Session(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("salamat_session", Context.MODE_PRIVATE)

    val token: String get() = prefs.getString(KEY_TOKEN, "").orEmpty()
    val userId: String get() = prefs.getString(KEY_ID, "").orEmpty()
    val name: String get() = prefs.getString(KEY_NAME, "").orEmpty()
    val username: String get() = prefs.getString(KEY_USERNAME, "").orEmpty()
    val email: String get() = prefs.getString(KEY_EMAIL, "").orEmpty()
    val avatar: String get() = prefs.getString(KEY_AVATAR, "").orEmpty()

    val isLoggedIn: Boolean get() = token.isNotBlank() && userId.isNotBlank()

    /**
     * Fixed hosted backend. NOT user-configurable — there is no server-settings
     * UI anywhere; the app always connects to this address in core code.
     */
    val serverUrl: String get() = DEFAULT_SERVER

    fun saveAuth(token: String, user: User) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_ID, user.id)
            .putString(KEY_NAME, user.name)
            .putString(KEY_USERNAME, user.username)
            .putString(KEY_EMAIL, user.email.orEmpty())
            .putString(KEY_AVATAR, user.avatar.orEmpty())
            .apply()
    }

    fun updateUser(user: User) {
        prefs.edit()
            .putString(KEY_NAME, user.name)
            .putString(KEY_USERNAME, user.username)
            .putString(KEY_EMAIL, user.email.orEmpty())
            .putString(KEY_AVATAR, user.avatar.orEmpty())
            .apply()
    }

    fun currentUser(): User = User(
        id = userId,
        name = name.ifBlank { username },
        username = username,
        email = email,
        avatar = avatar.ifBlank { null },
        online = true
    )

    fun clearAuth() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_ID)
            .remove(KEY_NAME)
            .remove(KEY_USERNAME)
            .remove(KEY_EMAIL)
            .remove(KEY_AVATAR)
            .apply()
    }

    companion object {
        /**
         * Hosted Salamat backend on Wispbyte. The app connects here automatically;
         * no local Node.js server and no manual server-address entry are needed.
         * Public IP + allocated external port provided by the host.
         */
        const val DEFAULT_SERVER = "http://78.154.103.14:17159"

        private const val KEY_TOKEN = "token"
        private const val KEY_ID = "user_id"
        private const val KEY_NAME = "user_name"
        private const val KEY_USERNAME = "username"
        private const val KEY_EMAIL = "email"
        private const val KEY_AVATAR = "avatar"
    }
}
