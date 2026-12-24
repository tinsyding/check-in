package com.jf.checkin.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 爱问云 AI 批改工作台（云端服务）连接配置与凭据加密仓库。
 *
 * 使用 AndroidKeyStore AES-256-GCM 加密保存工作台账号、密码与 Bearer Token，
 * 其余非敏感 UI 偏好（回溯天数、分组方式、自动提交开关）明文存 SharedPreferences。
 */
class GraderCredentialVault(context: Context) {

    data class Config(
        val serverUrl: String,
        val username: String,
        val password: String,
        val token: String
    ) {
        val isConfigured: Boolean
            get() = serverUrl.isNotBlank() && (token.isNotBlank() || (username.isNotBlank() && password.isNotEmpty()))
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "jf_grader_vault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "jf-grader-credentials-v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_ENCRYPTED = "encrypted"
        private const val KEY_IV = "iv"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_DAYS = "hw_days"
        private const val KEY_INCLUDE_ALL = "hw_include_all"
        private const val KEY_GROUP_MODE = "hw_group_mode"
        private const val KEY_AUTO_COMMIT = "auto_commit_each"
        private const val KEY_AUTO_COMMIT_LIGHTS = "auto_commit_lights"
        private const val KEY_SELECTED_MODEL = "selected_model"
        private const val KEY_CONCURRENCY = "concurrency"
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

    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_SERVER_URL, normalizeServerUrl(value)).apply()
        }

    var lookbackDays: Int
        get() = prefs.getInt(KEY_DAYS, 30)
        set(value) {
            prefs.edit().putInt(KEY_DAYS, value).apply()
        }

    var includeAllHomeworks: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_ALL, false)
        set(value) {
            prefs.edit().putBoolean(KEY_INCLUDE_ALL, value).apply()
        }

    var groupMode: String
        get() = prefs.getString(KEY_GROUP_MODE, "class") ?: "class"
        set(value) {
            prefs.edit().putString(KEY_GROUP_MODE, if (value == "task") "task" else "class").apply()
        }

    var autoCommitEach: Boolean
        get() = prefs.getBoolean(KEY_AUTO_COMMIT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_COMMIT, value).apply()
        }

    var autoCommitLights: List<String>
        get() {
            val raw = prefs.getString(KEY_AUTO_COMMIT_LIGHTS, null) ?: return listOf("green", "yellow")
            return try {
                val arr = JSONArray(raw)
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v in listOf("green", "yellow", "red") && v !in out) out.add(v)
                }
                if (out.isEmpty()) listOf("green", "yellow") else out
            } catch (_: Exception) {
                listOf("green", "yellow")
            }
        }
        set(value) {
            val valid = listOf("green", "yellow", "red").filter { it in value }
            val finalLights = if (valid.isEmpty()) listOf("green") else valid
            val arr = JSONArray()
            finalLights.forEach { arr.put(it) }
            prefs.edit().putString(KEY_AUTO_COMMIT_LIGHTS, arr.toString()).apply()
        }

    var selectedModel: String
        get() = prefs.getString(KEY_SELECTED_MODEL, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_SELECTED_MODEL, value.trim()).apply()
        }

    var concurrency: Int
        get() = prefs.getInt(KEY_CONCURRENCY, 2).coerceIn(1, 3)
        set(value) {
            prefs.edit().putInt(KEY_CONCURRENCY, value.coerceIn(1, 3)).apply()
        }

    fun hasCredentials(): Boolean = prefs.contains(KEY_ENCRYPTED) && prefs.contains(KEY_IV)

    fun save(serverUrl: String, username: String, password: String, token: String): Boolean {
        val normUrl = normalizeServerUrl(serverUrl)
        if (normUrl.isEmpty()) return false
        return try {
            val secretKey = getOrCreateKey(create = true) ?: return false
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val raw = JSONObject()
                .put("serverUrl", normUrl)
                .put("username", username.trim())
                .put("password", password)
                .put("token", token.trim())
                .toString()
                .toByteArray(StandardCharsets.UTF_8)
            val encrypted = cipher.doFinal(raw)
            prefs.edit()
                .putString(KEY_SERVER_URL, normUrl)
                .putString(KEY_ENCRYPTED, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun updateToken(newToken: String): Boolean {
        val current = load() ?: return false
        return save(current.serverUrl, current.username, current.password, newToken)
    }

    fun load(): Config? {
        if (!hasCredentials()) return null
        return try {
            val secretKey = getOrCreateKey(create = false) ?: return null
            val iv = Base64.decode(prefs.getString(KEY_IV, ""), Base64.NO_WRAP)
            val encrypted = Base64.decode(prefs.getString(KEY_ENCRYPTED, ""), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val raw = cipher.doFinal(encrypted)
            val json = JSONObject(String(raw, StandardCharsets.UTF_8))
            val url = normalizeServerUrl(json.optString("serverUrl", serverUrl))
            if (url.isEmpty()) return null
            Config(
                serverUrl = url,
                username = json.optString("username", "").trim(),
                password = json.optString("password", ""),
                token = json.optString("token", "").trim()
            )
        } catch (_: Exception) {
            clearSession()
            null
        }
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_ENCRYPTED)
            .remove(KEY_IV)
            .apply()
    }
}
