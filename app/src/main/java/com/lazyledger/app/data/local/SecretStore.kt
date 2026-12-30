package com.lazyledger.app.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SecretStatus(
    val hasCloudBridgeToken: Boolean = false,
    val hasDeepSeekKey: Boolean = false,
    val hasGeminiKey: Boolean = false
)

/**
 * Hardware-backed Android Keystore (AES/GCM/NoPadding) secret storage for
 * the personal cloud bridge bearer token and optional BYOK API keys.
 */
class SecretStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(readStatus())
    val statusFlow: StateFlow<SecretStatus> = _status.asStateFlow()

    fun getCloudBridgeToken(): String = readSecret(KEY_CLOUD_TOKEN)
    fun getDeepSeekApiKey(): String = readSecret(KEY_DEEPSEEK)
    fun getGeminiApiKey(): String = readSecret(KEY_GEMINI)

    fun saveCloudBridgeToken(token: String) {
        writeSecret(KEY_CLOUD_TOKEN, token.trim())
        _status.value = readStatus()
    }

    fun saveDeepSeekApiKey(key: String) {
        writeSecret(KEY_DEEPSEEK, key.trim())
        _status.value = readStatus()
    }

    fun saveGeminiApiKey(key: String) {
        writeSecret(KEY_GEMINI, key.trim())
        _status.value = readStatus()
    }

    private fun readStatus(): SecretStatus = SecretStatus(
        hasCloudBridgeToken = getCloudBridgeToken().isNotBlank(),
        hasDeepSeekKey = getDeepSeekApiKey().isNotBlank(),
        hasGeminiKey = getGeminiApiKey().isNotBlank()
    )

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun writeSecret(prefKey: String, plaintext: String) {
        if (plaintext.isBlank()) {
            prefs.edit().remove(prefKey).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        prefs.edit().putString(prefKey, encoded).apply()
    }

    private fun readSecret(prefKey: String): String {
        val encoded = prefs.getString(prefKey, null) ?: return ""
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LENGTH) return ""
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lazyledger_secrets_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "lazyledger_encrypted_secrets"

        private const val KEY_CLOUD_TOKEN = "cloud_bridge_token"
        private const val KEY_DEEPSEEK = "deepseek_api_key"
        private const val KEY_GEMINI = "gemini_api_key"
    }
}
