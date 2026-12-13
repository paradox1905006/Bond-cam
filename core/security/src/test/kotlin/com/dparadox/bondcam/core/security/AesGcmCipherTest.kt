package com.dparadox.bondcam.core.security

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AesGcmCipherTest {

    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = AesGcmCipher { key }
    private val secret = "rtsp-password-123".toByteArray()

    @Test
    fun roundTripWithAad() {
        val aad = "camera_1".toByteArray()
        val blob = cipher.encrypt(secret, aad)
        assertArrayEquals(secret, cipher.decrypt(blob, aad))
    }

    @Test
    fun sameInputProducesDifferentBlobs() {
        assertFalse(cipher.encrypt(secret).contentEquals(cipher.encrypt(secret)))
    }

    @Test
    fun tamperedBlobIsRejected() {
        val blob = cipher.encrypt(secret)
        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 0x01).toByte()
        assertThrows(SecretDecryptionException::class.java) { cipher.decrypt(blob) }
    }

    @Test
    fun wrongAadIsRejected() {
        val blob = cipher.encrypt(secret, "a".toByteArray())
        assertThrows(SecretDecryptionException::class.java) { cipher.decrypt(blob, "b".toByteArray()) }
    }

    @Test
    fun truncatedBlobIsRejected() {
        assertThrows(SecretDecryptionException::class.java) { cipher.decrypt(ByteArray(5)) }
    }
}
