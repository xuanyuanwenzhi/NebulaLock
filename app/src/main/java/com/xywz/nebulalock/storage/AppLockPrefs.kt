package com.xywz.nebulalock.storage

import android.content.Context
import java.security.MessageDigest

object AppLockPrefs {
    private const val PREF_NAME = "nebula_lock_security"

    private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
    private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
    private const val KEY_PATTERN_HASH = "pattern_hash"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isAppLockEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_APP_LOCK_ENABLED, false)
    }

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
    }

    fun isBiometricEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, false)
    }

    fun setBiometricEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun hasPattern(context: Context): Boolean {
        return prefs(context).getString(KEY_PATTERN_HASH, null)?.isNotBlank() == true
    }

    fun savePattern(context: Context, pattern: List<Int>) {
        val hash = sha256(pattern.joinToString("-"))
        prefs(context).edit().putString(KEY_PATTERN_HASH, hash).apply()
    }

    fun verifyPattern(context: Context, pattern: List<Int>): Boolean {
        val saved = prefs(context).getString(KEY_PATTERN_HASH, null) ?: return false
        return saved == sha256(pattern.joinToString("-"))
    }

    fun clearAll(context: Context) {
        prefs(context).edit()
            .remove(KEY_PATTERN_HASH)
            .putBoolean(KEY_APP_LOCK_ENABLED, false)
            .putBoolean(KEY_BIOMETRIC_ENABLED, false)
            .apply()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}