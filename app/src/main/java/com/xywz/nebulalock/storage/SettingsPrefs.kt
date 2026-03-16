package com.xywz.nebulalock.storage

import android.content.Context
import android.content.SharedPreferences

object SettingsPrefs {
    private const val PREFS_NAME = "nebula_lock_settings"
    private const val KEY_SCREEN_SECURE = "screen_secure_enabled"

    private fun getPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isScreenSecureEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_SCREEN_SECURE, false)

    fun setScreenSecureEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SCREEN_SECURE, enabled).apply()
    }
}