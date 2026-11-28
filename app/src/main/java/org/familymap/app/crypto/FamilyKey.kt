package org.familymap.app.crypto

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The family key is a random 32-byte secret that is created on the first phone
 * and copied to the other phones by scanning a QR code. It never touches the
 * server. Everything the app uploads is sealed with AES-256-GCM under a key
 * derived from it, and the server only ever sees random-looking bytes.
 *
 * Two values are derived with HKDF-SHA256:
 *  - the encryption key
 *  - the "family id", an unguessable folder name on the server
 */
class FamilyKey(val secret: ByteArray) {
    init {
        require(secret.size == 32) { "family key must be 32 bytes" }
    }

    private val encKey: ByteArray = hkdf(secret, "familymap/v1/enc", 32)
    val familyId: String = hkdf(secret, "familymap/v1/id", 16).toHex()

    /** Encrypts [plain]; [context] (e.g. the server path) is authenticated too. */
    fun seal(plain: ByteArray, context: String): String {
        val nonce = ByteArray(NONCE_LEN).also { rng.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(context.toByteArray())
        val out = nonce + c.doFinal(plain)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out)
    }

    /** Returns null if the data was not made with this family key or was tampered with. */
    fun open(sealed: String, context: String): ByteArray? = try {
        val raw = Base64.getUrlDecoder().decode(sealed)
        if (raw.size < NONCE_LEN + 16) null else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"), GCMParameterSpec(128, raw, 0, NONCE_LEN))
            c.updateAAD(context.toByteArray())
            c.doFinal(raw, NONCE_LEN, raw.size - NONCE_LEN)
        }
    } catch (e: Exception) {
        null
    }

    fun sealString(plain: String, context: String) = seal(plain.toByteArray(), context)
    fun openString(sealed: String, context: String) = open(sealed, context)?.let { String(it) }

    /** Text form used inside the pairing QR code. */
    fun toCode(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(secret)

    companion object {
        private const val NONCE_LEN = 12
        private val rng = SecureRandom()

        fun generate(): FamilyKey = FamilyKey(ByteArray(32).also { rng.nextBytes(it) })

        const val LINK_PREFIX = "familymap://join/"

        /** Accepts either the raw code or the full familymap://join/... link. */
        fun fromCode(text: String): FamilyKey? = try {
            val code = text.trim().removePrefix(LINK_PREFIX).trim()
            val bytes = Base64.getUrlDecoder().decode(code)
            if (bytes.size == 32) FamilyKey(bytes) else null
        } catch (e: Exception) {
            null
        }

        fun hkdf(ikm: ByteArray, info: String, len: Int): ByteArray {
            val salt = ByteArray(32)
            val prk = hmac(salt, ikm)
            var t = ByteArray(0)
            val out = java.io.ByteArrayOutputStream()
            var i = 1
            while (out.size() < len) {
                t = hmac(prk, t + info.toByteArray() + byteArrayOf(i.toByte()))
                out.write(t)
                i++
            }
            return out.toByteArray().copyOf(len)
        }

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
            val m = Mac.getInstance("HmacSHA256")
            m.init(SecretKeySpec(key, "HmacSHA256"))
            return m.doFinal(data)
        }
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
