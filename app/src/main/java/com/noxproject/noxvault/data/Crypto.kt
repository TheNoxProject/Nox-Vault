package com.noxproject.noxvault.data

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted, iterated SHA-256 hashing (PBKDF2-HMAC-SHA256).
 * Secrets are never stored in plaintext; only "salt:hash" strings are kept,
 * and those live inside EncryptedSharedPreferences (Android Keystore backed).
 */
object Crypto {
    private const val ITERATIONS = 60_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private val random = SecureRandom()

    private fun derive(secret: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun hash(secret: String): String {
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val h = derive(secret, salt)
        return b64(salt) + ":" + b64(h)
    }

    fun verify(secret: String, stored: String?): Boolean {
        if (stored.isNullOrEmpty()) return false
        val parts = stored.split(":")
        if (parts.size != 2) return false
        return try {
            val salt = Base64.decode(parts[0], Base64.NO_WRAP)
            val expected = Base64.decode(parts[1], Base64.NO_WRAP)
            MessageDigest.isEqual(expected, derive(secret, salt))
        } catch (e: Exception) {
            false
        }
    }

    fun randomInt(bound: Int): Int = random.nextInt(bound)

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
}
