package com.jf.checkin.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 爱问云账号凭据本地加密仓库。
 *
 * 使用 AndroidKeyStore 生成的 AES-256-GCM 密钥对账号与密码密文存储，
 * 避免在 SharedPreferences 中明文落盘；同时维护安装级稳定 deviceId 和凭据版本号，
 * 供上层会话管理器在账号变更时自动失效旧会话。
 */
class AiwenCredentialVault(context: Context) {

    data class Credentials(
        val username: String,
        val password: String
    ) {
        val isComplete: Boolean
            get() = username.isNotBlank() && password.isNotEmpty()
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "jf_aiwen_vault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "jf-aiwen-credentials-v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_ENCRYPTED = "encrypted"
        private const val KEY_IV = "iv"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_TYPE = "device_type"
        private const val KEY_VERSION = "credentials_version"

        const val DEFAULT_DEVICE_TYPE = "android"
        val VALID_DEVICE_TYPES = listOf("android", "ios", "ipad", "pc")

        fun normalizeDeviceType(raw: String?): String {
            val v = raw?.trim()?.lowercase().orEmpty()
            return if (v in VALID_DEVICE_TYPES) v else DEFAULT_DEVICE_TYPE
        }
    }

    private fun getOrCreateKey(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER)
        store.load(null)
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null || !create) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun hasCredentials(): Boolean = prefs.contains(KEY_ENCRYPTED) && prefs.contains(KEY_IV)

    val credentialsVersion: Long
        get() = prefs.getLong(KEY_VERSION, 0L)

    var deviceType: String
        get() = normalizeDeviceType(prefs.getString(KEY_DEVICE_TYPE, DEFAULT_DEVICE_TYPE))
        set(value) {
            val norm = normalizeDeviceType(value)
            val prev = deviceType
            if (norm == prev) return
            val nextVersion = prefs.getLong(KEY_VERSION, 0L) + 1L
            prefs.edit()
                .putString(KEY_DEVICE_TYPE, norm)
                .putLong(KEY_VERSION, nextVersion)
                .apply()
        }

    fun getOrCreateDeviceId(type: String = deviceType): String {
        val norm = normalizeDeviceType(type)
        val key = if (norm == DEFAULT_DEVICE_TYPE) KEY_DEVICE_ID else "${KEY_DEVICE_ID}_$norm"
        val existing = prefs.getString(key, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "$norm-${UUID.randomUUID()}"
        prefs.edit().putString(key, created).apply()
        return created
    }

    fun save(username: String, password: String): Boolean {
        val trimmedUser = username.trim()
        if (trimmedUser.isEmpty() || password.isEmpty()) {
            clear()
            return true
        }
        return try {
            val secretKey = getOrCreateKey(create = true) ?: return false
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val raw = JSONObject()
                .put("username", trimmedUser)
                .put("password", password)
                .toString()
                .toByteArray(StandardCharsets.UTF_8)
            val encrypted = cipher.doFinal(raw)
            val nextVersion = prefs.getLong(KEY_VERSION, 0L) + 1L
            prefs.edit()
                .putString(KEY_ENCRYPTED, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putLong(KEY_VERSION, nextVersion)
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun load(): Credentials? {
        if (!hasCredentials()) return null
        return try {
            val secretKey = getOrCreateKey(create = false) ?: return null
            val iv = Base64.decode(prefs.getString(KEY_IV, ""), Base64.NO_WRAP)
            val encrypted = Base64.decode(prefs.getString(KEY_ENCRYPTED, ""), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val raw = cipher.doFinal(encrypted)
            val json = JSONObject(String(raw, StandardCharsets.UTF_8))
            val user = json.optString("username", "").trim()
            val pass = json.optString("password", "")
            if (user.isEmpty() || pass.isEmpty()) null else Credentials(user, pass)
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        val nextVersion = prefs.getLong(KEY_VERSION, 0L) + 1L
        prefs.edit()
            .remove(KEY_ENCRYPTED)
            .remove(KEY_IV)
            .putLong(KEY_VERSION, nextVersion)
            .apply()
    }
}
