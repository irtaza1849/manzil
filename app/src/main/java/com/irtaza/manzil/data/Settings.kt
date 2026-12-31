package com.irtaza.manzil.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Small settings kept in SharedPreferences.
 * The Gemini key is encrypted with a key that never leaves the phone's Android Keystore.
 * The settings password is stored only as a salted PBKDF2 hash. It starts as "password" (owner's choice)
 * and the app asks the owner to change it after first use.
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("manzil_settings", Context.MODE_PRIVATE)

    var theme: String
        get() = prefs.getString("theme", "system") ?: "system"
        set(v) = prefs.edit().putString("theme", v).apply()

    var reminderOn: Boolean
        get() = prefs.getBoolean("reminder_on", false)
        set(v) = prefs.edit().putBoolean("reminder_on", v).apply()

    var reminderHour: Int
        get() = prefs.getInt("reminder_hour", 19)
        set(v) = prefs.edit().putInt("reminder_hour", v).apply()

    var reminderMinute: Int
        get() = prefs.getInt("reminder_minute", 0)
        set(v) = prefs.edit().putInt("reminder_minute", v).apply()

    var model: String
        get() = prefs.getString("gemini_model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = prefs.edit().putString("gemini_model", v.trim().ifEmpty { DEFAULT_MODEL }).apply()

    var lastSync: Long
        get() = prefs.getLong("last_sync", 0)
        set(v) = prefs.edit().putLong("last_sync", v).apply()

    var lastSyncNote: String
        get() = prefs.getString("last_sync_note", "") ?: ""
        set(v) = prefs.edit().putString("last_sync_note", v).apply()

    var section: String
        get() = prefs.getString("section", "css") ?: "css"
        set(v) = prefs.edit().putString("section", v).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", true)
        set(v) = prefs.edit().putBoolean("wifi_only", v).apply()

    // ---- Password gate ----

    val passwordIsDefault: Boolean get() = !prefs.contains("pw_hash")

    fun checkPassword(input: String): Boolean {
        val hash = prefs.getString("pw_hash", null) ?: return input == DEFAULT_PASSWORD
        val salt = Base64.decode(prefs.getString("pw_salt", ""), Base64.NO_WRAP)
        return MessageDigest.isEqual(Base64.decode(hash, Base64.NO_WRAP), pbkdf2(input, salt))
    }

    fun setPassword(newPassword: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString("pw_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pw_hash", Base64.encodeToString(pbkdf2(newPassword, salt), Base64.NO_WRAP))
            .apply()
    }

    private fun pbkdf2(pw: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw.toCharArray(), salt, 20_000, 256)).encoded

    // ---- Gemini key (encrypted) ----

    val hasApiKey: Boolean get() = prefs.contains("api_key_enc")

    /** Shows only the last 4 characters, for the settings screen. */
    val apiKeyHint: String get() = apiKey()?.takeLast(4)?.let { "••••$it" } ?: "Not added"

    fun saveApiKey(key: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val enc = cipher.doFinal(key.trim().toByteArray())
        prefs.edit()
            .putString("api_key_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("api_key_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
            .apply()
    }

    fun removeApiKey() = prefs.edit().remove("api_key_iv").remove("api_key_enc").apply()

    fun apiKey(): String? = runCatching {
        val iv = Base64.decode(prefs.getString("api_key_iv", null) ?: return null, Base64.NO_WRAP)
        val enc = Base64.decode(prefs.getString("api_key_enc", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(enc))
    }.getOrNull()

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    companion object {
        const val DEFAULT_PASSWORD = "password"
        const val DEFAULT_MODEL = "gemini-helium"
        private const val ALIAS = "manzil_api_key"
    }
}
