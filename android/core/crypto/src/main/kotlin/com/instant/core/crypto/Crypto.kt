package com.instant.core.crypto

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * PRD §6 "Non-negotiable": no custom cryptography. Every primitive below is either the JDK's
 * built-in JCE (AES-GCM, SHA-256, HMAC — FIPS-validatable providers) or the JDK's built-in
 * X25519 (java.security "XDH", available since JDK 11; this environment runs JDK 21).
 *
 * On the real Android target this same API surface should be backed by Android Keystore /
 * Google Tink instead of raw JCE — see README section "Porting notes". The contract (function
 * signatures below) does not change, which is why it's safe to validate here on the JVM.
 */
object Crypto {

    private const val CURVE = "XDH"
    private const val CURVE_PARAM = "X25519"
    private const val AES = "AES"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val NONCE_BYTES = 12
    private const val HMAC = "HmacSHA256"

    private val random = SecureRandom()

    fun generateEphemeralKeyPair(): KeyPair =
        KeyPairGenerator.getInstance(CURVE).apply {
            initialize(java.security.spec.NamedParameterSpec(CURVE_PARAM))
        }.generateKeyPair()

    /** Derive the raw shared secret from our private key + the peer's encoded public key. */
    fun agree(ourKeyPair: KeyPair, peerPublicKeyEncoded: ByteArray): ByteArray {
        val kf = KeyFactory.getInstance(CURVE)
        val peerPublicKey = kf.generatePublic(X509EncodedKeySpec(peerPublicKeyEncoded))
        val ka = KeyAgreement.getInstance(CURVE)
        ka.init(ourKeyPair.private)
        ka.doPhase(peerPublicKey, true)
        return ka.generateSecret()
    }

    /**
     * HKDF-style expand (RFC 5869, simplified single-extract/expand since our IKM is already
     * high-entropy DH output) used to turn the shared secret into independent session keys.
     */
    fun deriveKey(sharedSecret: ByteArray, info: String, lengthBytes: Int = 32): ByteArray {
        val mac = Mac.getInstance(HMAC)
        val prk = run {
            mac.init(SecretKeySpec(ByteArray(32), HMAC)) // salt = 0 per RFC 5869 §2.2 default
            mac.doFinal(sharedSecret)
        }
        val out = ByteArray(lengthBytes)
        var generated = 0
        var previousBlock = ByteArray(0)
        var counter = 1
        mac.init(SecretKeySpec(prk, HMAC))
        while (generated < lengthBytes) {
            mac.reset()
            mac.update(previousBlock)
            mac.update(info.toByteArray(Charsets.UTF_8))
            mac.update(counter.toByte())
            val block = mac.doFinal()
            val toCopy = minOf(block.size, lengthBytes - generated)
            block.copyInto(out, generated, 0, toCopy)
            generated += toCopy
            previousBlock = block
            counter++
        }
        return out
    }

    /**
     * FR-03: six-word / numeric Short Authentication String, derived from the handshake
     * transcript (both ephemeral public keys + sessionId) so it can't be precomputed before
     * the real handshake happens, and both devices must compute the same value to proceed.
     */
    fun deriveSas(transcript: ByteArray, digits: Int = 6): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(transcript)
        val code = ((digest[0].toInt() and 0xFF) shl 16) or
            ((digest[1].toInt() and 0xFF) shl 8) or
            (digest[2].toInt() and 0xFF)
        val modulus = Math.pow(10.0, digits.toDouble()).toInt()
        return (code % modulus).toString().padStart(digits, '0')
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * AEAD-encrypt one chunk. Associated data binds sessionId + fileId + chunkIndex +
     * manifestVersion per PRD crypto baseline, so a chunk replayed into a different
     * session/file/position fails authentication rather than silently decrypting.
     */
    fun encryptChunk(key: ByteArray, plaintext: ByteArray, associatedData: ByteArray): EncryptedChunk {
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, AES), GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(associatedData)
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedChunk(nonce, ciphertext)
    }

    /** Throws AEADBadTagException (via Cipher) if the chunk was tampered with or misaddressed. */
    fun decryptChunk(key: ByteArray, chunk: EncryptedChunk, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, AES), GCMParameterSpec(GCM_TAG_BITS, chunk.nonce))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(chunk.ciphertext)
    }
}

data class EncryptedChunk(val nonce: ByteArray, val ciphertext: ByteArray)
