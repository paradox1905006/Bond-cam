package com.dparadox.bondcam.core.security

/** Authenticated encryption for small secrets. Output is self-contained: IV + ciphertext + tag. */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray

    /** @throws SecretDecryptionException if the blob is corrupt, tampered with, or the key is gone. */
    fun decrypt(blob: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray
}

class SecretDecryptionException(message: String, cause: Throwable? = null) : Exception(message, cause)
