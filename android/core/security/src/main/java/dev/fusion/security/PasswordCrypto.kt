// SPDX-License-Identifier: Apache-2.0
package dev.fusion.security

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable password backup envelope, not a Keystore vault or a password recovery scheme.
 * New FSB2: magic(4) | salt(16) | IV(12) | AES256-GCM ciphertext + tag(16).
 * PBKDF2-HMAC-SHA256, fixed 600000 iterations; the 32-byte header is authenticated as AAD.
 * FSB1 remains decrypt-only compatible: 210000 iterations, no AAD. There is no attacker-
 * supplied work factor. Random salt/IV come from platform SecureRandom per encryption.
 * Password buffers belong to caller; temporary derivation arrays are cleared best-effort.
 * JVM/Android copies, Strings, provider internals and GC prevent any erasure guarantee.
 */
object PasswordCrypto {
    const val MAX_PLAINTEXT_BYTES = 16 * 1024 * 1024
    const val OVERHEAD_BYTES = 48
    const val MAX_PASSWORD_UNITS = 1024
    private const val HEADER = 32
    private const val ITERATIONS = 600_000
    private const val LEGACY_ITERATIONS = 210_000
    class BadContainer(message: String) : Exception(message)

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        var bytes: ByteArray? = null
        try {
            bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally { spec.clearPassword(); bytes?.fill(0) }
    }
    private fun checkPassword(password: CharArray) {
        require(password.size in 1..MAX_PASSWORD_UNITS) { "Password length outside 1..1024 UTF-16 units" }
        // No normalization: the exact password matters. Refuse malformed surrogate pairs.
        var i = 0
        while (i < password.size) {
            val c = password[i++]
            if (c.isHighSurrogate()) require(i < password.size && password[i++].isLowSurrogate()) { "Malformed password" }
            else require(!c.isLowSurrogate()) { "Malformed password" }
        }
    }
    fun encrypt(password: CharArray, plaintext: ByteArray): ByteArray {
        checkPassword(password)
        require(plaintext.size <= MAX_PLAINTEXT_BYTES) { "Backup plaintext too large" }
        val header = ByteArray(HEADER)
        "FSB2".toByteArray(Charsets.US_ASCII).copyInto(header)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        salt.copyInto(header, 4); iv.copyInto(header, 20)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(plaintext)
    }
    fun decrypt(password: CharArray, container: ByteArray): ByteArray {
        checkPassword(password)
        if (container.size !in OVERHEAD_BYTES..MAX_PLAINTEXT_BYTES + OVERHEAD_BYTES) throw BadContainer("Fusion backup size outside bounds")
        val magic = String(container, 0, 4, Charsets.US_ASCII)
        if (magic != "FSB1" && magic != "FSB2") throw BadContainer("Unknown Fusion backup envelope")
        val header = container.copyOfRange(0, HEADER)
        val salt = header.copyOfRange(4, 20)
        val iv = header.copyOfRange(20, HEADER)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt, if (magic == "FSB1") LEGACY_ITERATIONS else ITERATIONS), GCMParameterSpec(128, iv))
        if (magic == "FSB2") cipher.updateAAD(header)
        // Entire tag is checked before returning any plaintext; no streaming unauthenticated writes.
        return cipher.doFinal(container, HEADER, container.size - HEADER)
    }
}
