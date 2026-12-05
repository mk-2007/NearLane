package com.instant.core.protocol

import com.instant.core.crypto.Crypto
import com.instant.core.crypto.EncryptedChunk
import com.instant.core.model.Manifest
import java.nio.ByteBuffer
import java.security.KeyPair
import java.security.PublicKey
import java.util.UUID

/** PRD §7 "Transfer protocol", phase 1: what a QR invitation carries — nothing more. */
data class Invitation(
    val version: Int = 1,
    val sessionId: String,
    val publicKeyEncoded: ByteArray,
    val expiresAtEpochMillis: Long
) {
    fun isExpired(nowEpochMillis: Long) = nowEpochMillis >= expiresAtEpochMillis

    companion object {
        const val EXPIRY_MILLIS = 120_000L // FR-02: 120 seconds, single-use
    }
}

/**
 * One side (sender or receiver) of a pairing handshake. Each call to [SessionHandshake.start]
 * generates fresh key material — FR-02/crypto baseline: no persistent identity.
 */
class SessionHandshake private constructor(
    val sessionId: String,
    private val keyPair: KeyPair
) {
    private var sharedSecret: ByteArray? = null
    private var sasCache: String? = null

    val publicKeyEncoded: ByteArray get() = keyPair.public.encoded

    fun buildInvitation(nowEpochMillis: Long): Invitation =
        Invitation(
            sessionId = sessionId,
            publicKeyEncoded = publicKeyEncoded,
            expiresAtEpochMillis = nowEpochMillis + Invitation.EXPIRY_MILLIS
        )

    /** Completes the DH exchange against the peer's public key and derives the SAS. */
    fun completeWithPeer(peerPublicKeyEncoded: ByteArray): String {
        val secret = Crypto.agree(keyPair, peerPublicKeyEncoded)
        sharedSecret = secret
        // Canonical (order-independent) transcript: both sides must land on the same bytes
        // regardless of which one is "ours" vs "peer's", so sort the two public keys first.
        val (first, second) = canonicalOrder(publicKeyEncoded, peerPublicKeyEncoded)
        val transcript = sessionId.toByteArray(Charsets.UTF_8) + first + second
        val sas = Crypto.deriveSas(transcript)
        sasCache = sas
        return sas
    }

    /** Only call after both devices' users have confirmed the matching SAS (FR-03). */
    fun sessionKey(): ByteArray {
        val secret = checkNotNull(sharedSecret) { "handshake not completed" }
        return Crypto.deriveKey(secret, info = "instant-session-key/$sessionId")
    }

    companion object {
        fun start(sessionId: String = UUID.randomUUID().toString()) =
            SessionHandshake(sessionId, Crypto.generateEphemeralKeyPair())

        private fun canonicalOrder(a: ByteArray, b: ByteArray): Pair<ByteArray, ByteArray> {
            val cmp = compareBytes(a, b)
            return if (cmp <= 0) a to b else b to a
        }

        private fun compareBytes(a: ByteArray, b: ByteArray): Int {
            val len = minOf(a.size, b.size)
            for (i in 0 until len) {
                val diff = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (diff != 0) return diff
            }
            return a.size - b.size
        }
    }
}

/**
 * Associated data for one chunk's AEAD encryption, per crypto baseline:
 * "associated data includes session ID, file ID, chunk index, and manifest version".
 * Fixed binary layout so both sides build byte-identical AAD without a serialization library.
 */
object ChunkFraming {
    fun associatedData(sessionId: String, fileId: String, chunkIndex: Long, manifestVersion: Int): ByteArray {
        val sessionBytes = sessionId.toByteArray(Charsets.UTF_8)
        val fileBytes = fileId.toByteArray(Charsets.UTF_8)
        val buffer = ByteBuffer.allocate(4 + sessionBytes.size + 4 + fileBytes.size + 8 + 4)
        buffer.putInt(sessionBytes.size); buffer.put(sessionBytes)
        buffer.putInt(fileBytes.size); buffer.put(fileBytes)
        buffer.putLong(chunkIndex)
        buffer.putInt(manifestVersion)
        return buffer.array()
    }
}

/** Signs/verifies a manifest inside the already-authenticated session (FR-06). */
object ManifestSigner {
    fun sign(manifest: Manifest, sessionKey: ByteArray): ByteArray {
        val canonical = canonicalBytes(manifest)
        val chunk = Crypto.encryptChunk(sessionKey, canonical, associatedData = "manifest".toByteArray())
        return chunk.nonce + chunk.ciphertext
    }

    fun verify(manifest: Manifest, sessionKey: ByteArray, signature: ByteArray): Boolean = try {
        val nonce = signature.copyOfRange(0, 12)
        val ciphertext = signature.copyOfRange(12, signature.size)
        val decrypted = Crypto.decryptChunk(
            sessionKey,
            EncryptedChunk(nonce, ciphertext),
            associatedData = "manifest".toByteArray()
        )
        decrypted.contentEquals(canonicalBytes(manifest))
    } catch (_: Exception) {
        false
    }

    private fun canonicalBytes(manifest: Manifest): ByteArray =
        buildString {
            append(manifest.manifestVersion).append('|')
            append(manifest.sessionId).append('|')
            manifest.files.sortedBy { it.relativePath }.forEach {
                append(it.relativePath).append(':').append(it.sizeBytes).append(':').append(it.sha256).append(';')
            }
        }.toByteArray(Charsets.UTF_8)
}
