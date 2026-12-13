package com.dparadox.bondcam.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Holds the master AES key inside the Android Keystore. The key never leaves the device and is
 * never exported or uploaded (spec section 31). Backups are disabled in the manifest so
 * encrypted blobs are never restored onto a device that lacks this key.
 */
class KeystoreKeyProvider(private val alias: String = DEFAULT_ALIAS) {

    private val lock = Any()

    fun getOrCreateKey(): SecretKey = synchronized(lock) { load() ?: create() }

    private fun load(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    private fun create(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_ALIAS = "bondcam_master_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
