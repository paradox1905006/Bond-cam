package com.dparadox.bondcam.core.security

import android.content.Context
import android.content.SharedPreferences
import java.util.Base64

/** Well-known secret names. Values are entered by the user inside the app, never bundled. */
object SecretNames {
    const val TELEGRAM_API_ID = "telegram_api_id"
    const val TELEGRAM_API_HASH = "telegram_api_hash"
    const val TELEGRAM_BOT_TOKEN = "telegram_bot_token"
    const val TDLIB_DATABASE_KEY = "tdlib_database_key"
}

interface SecretStore {
    fun put(name: String, value: String)

    /** @throws SecretDecryptionException when a stored value cannot be decrypted. Never silently deleted. */
    fun get(name: String): String?
    fun remove(name: String)
    fun contains(name: String): Boolean
}

/** Stores each secret as Base64(AES-GCM blob), bound to its own name through the AAD. */
class CipherSecretStore(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher,
) : SecretStore {

    override fun put(name: String, value: String) {
        val blob = cipher.encrypt(value.toByteArray(Charsets.UTF_8), name.toByteArray(Charsets.UTF_8))
        val saved = prefs.edit().putString(name, Base64.getEncoder().encodeToString(blob)).commit()
        check(saved) { "Could not persist secret" }
    }

    override fun get(name: String): String? {
        val encoded = prefs.getString(name, null) ?: return null
        val blob = try {
            Base64.getDecoder().decode(encoded)
        } catch (e: IllegalArgumentException) {
            throw SecretDecryptionException("Stored secret is not valid Base64", e)
        }
        return String(cipher.decrypt(blob, name.toByteArray(Charsets.UTF_8)), Charsets.UTF_8)
    }

    override fun remove(name: String) {
        prefs.edit().remove(name).commit()
    }

    override fun contains(name: String): Boolean = prefs.contains(name)
}

fun createSecretStore(context: Context): SecretStore {
    val prefs = context.applicationContext.getSharedPreferences("bondcam_secrets", Context.MODE_PRIVATE)
    val keys = KeystoreKeyProvider()
    return CipherSecretStore(prefs, AesGcmCipher(keys::getOrCreateKey))
}
