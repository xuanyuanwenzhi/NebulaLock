package com.xywz.nebulalock

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.floor

object TotpManager {
    private const val PREFS_NAME = "totp_accounts"
    private lateinit var encryptedPrefs: SharedPreferences

    fun init(context: Context) {
        val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        encryptedPrefs = EncryptedSharedPreferences.create(
            PREFS_NAME,
            masterKeyAlias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveAccounts(context: Context, accounts: List<TwoFactorAccount>) {
        if (!::encryptedPrefs.isInitialized) init(context)
        val gson = Gson()
        val json = gson.toJson(accounts)
        encryptedPrefs.edit().putString("accounts", json).apply()
    }

    fun loadAccounts(context: Context): List<TwoFactorAccount> {
        if (!::encryptedPrefs.isInitialized) init(context)
        val json = encryptedPrefs.getString("accounts", null) ?: return emptyList()
        val type: Type = object : TypeToken<List<TwoFactorAccount>>() {}.type
        return Gson().fromJson(json, type) ?: emptyList()
    }

    /**
     * 生成 TOTP 验证码
     */
    fun generateTotp(
        secret: String,
        time: Long,
        algorithm: String = "SHA1",
        digits: Int = 6,
        period: Int = 30
    ): String? {
        val keyBytes = base32Decode(secret) ?: return null
        // 防止空密钥（例如输入空字符串或无效 Base32）
        if (keyBytes.isEmpty()) return null

        val counter = floor(time / 1000.0 / period).toLong()
        val counterBytes = longToBytes(counter)
        val hmac = computeHmac(keyBytes, counterBytes, algorithm) ?: return null
        val offset = hmac.last().toInt() and 0x0F
        val binary = ((hmac[offset].toInt() and 0x7F) shl 24) or
                ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
                ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
                (hmac[offset + 3].toInt() and 0xFF)
        val otp = binary % Math.pow(10.0, digits.toDouble()).toInt()
        return String.format("%0${digits}d", otp)
    }

    /**
     * 解析 otpauth:// 协议 URI
     * 格式示例：otpauth://totp/Example:alice@google.com?secret=JBSWY3DPEHPK3PXP&issuer=Example
     */
    fun parseUri(uri: String): Pair<String?, String?>? {
        if (!uri.startsWith("otpauth://")) return null
        val uriObj = android.net.Uri.parse(uri)
        val secret = uriObj.getQueryParameter("secret")?.uppercase()
        if (secret == null) return null

        // 获取标签，格式通常为 "issuer:account" 或 "account"
        val path = uriObj.path ?: return null
        val label = path.trim('/')
        val name = if (label.contains(':')) {
            label.substringAfter(':')
        } else {
            label
        }.ifEmpty { "未知账户" }
        return Pair(name, secret)
    }

    private fun computeHmac(key: ByteArray, data: ByteArray, algorithm: String): ByteArray? {
        val mac = try {
            Mac.getInstance("Hmac$algorithm")
        } catch (e: Exception) {
            return null
        }
        // key 不会为空，因为 generateTotp 已提前检查
        val secretKey = SecretKeySpec(key, "RAW")
        mac.init(secretKey)
        return mac.doFinal(data)
    }

    private fun longToBytes(value: Long): ByteArray {
        return byteArrayOf(
            ((value shr 56) and 0xFF).toByte(),
            ((value shr 48) and 0xFF).toByte(),
            ((value shr 40) and 0xFF).toByte(),
            ((value shr 32) and 0xFF).toByte(),
            ((value shr 24) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )
    }

    // Base32 解码（RFC 4648）
    private fun base32Decode(input: String): ByteArray? {
        val cleaned = input.replace("=", "").uppercase()
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var bits = 0
        var bitCount = 0
        val result = mutableListOf<Byte>()
        for (c in cleaned) {
            val index = alphabet.indexOf(c)
            if (index < 0) return null
            bits = (bits shl 5) or index
            bitCount += 5
            while (bitCount >= 8) {
                val byte = (bits shr (bitCount - 8)) and 0xFF
                result.add(byte.toByte())
                bitCount -= 8
            }
        }
        return result.toByteArray()
    }
}