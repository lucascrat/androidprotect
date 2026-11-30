package com.androidprotect.gravador.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("gravador_prefs", Context.MODE_PRIVATE)

    var sessionToken: String?
        get() = prefs.getString(KEY_TOKEN, null)
        set(v) = prefs.edit().putString(KEY_TOKEN, v).apply()

    var linkToken: String?
        get() = prefs.getString(KEY_LINK_TOKEN, null)
        set(v) = prefs.edit().putString(KEY_LINK_TOKEN, v).apply()

    var userEmail: String?
        get() = prefs.getString(KEY_EMAIL, null)
        set(v) = prefs.edit().putString(KEY_EMAIL, v).apply()

    var userName: String?
        get() = prefs.getString(KEY_NAME, null)
        set(v) = prefs.edit().putString(KEY_NAME, v).apply()

    var deviceToken: String?
        get() = prefs.getString(KEY_DEVICE_TOKEN, null)
        set(v) = prefs.edit().putString(KEY_DEVICE_TOKEN, v).apply()

    var deviceNickname: String?
        get() = prefs.getString(KEY_DEVICE_NICKNAME, null)
        set(v) = prefs.edit().putString(KEY_DEVICE_NICKNAME, v).apply()

    val isLoggedIn: Boolean
        get() = !sessionToken.isNullOrBlank()

    val isDeviceRegistered: Boolean
        get() = !deviceToken.isNullOrBlank()

    fun logout() = prefs.edit()
        .remove(KEY_TOKEN)
        .remove(KEY_LINK_TOKEN)
        .remove(KEY_EMAIL)
        .remove(KEY_NAME)
        .remove(KEY_DEVICE_TOKEN)
        .remove(KEY_DEVICE_NICKNAME)
        .apply()

    companion object {
        private const val KEY_TOKEN = "session_token"
        private const val KEY_LINK_TOKEN = "link_token"
        private const val KEY_EMAIL = "user_email"
        private const val KEY_NAME = "user_name"
        private const val KEY_DEVICE_TOKEN = "device_token"
        private const val KEY_DEVICE_NICKNAME = "device_nickname"
    }
}
