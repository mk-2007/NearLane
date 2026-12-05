package com.instant.core.transfer

import com.instant.core.crypto.Crypto
import com.instant.core.crypto.EncryptedChunk
import com.instant.core.model.FileEntry
import com.instant.core.protocol.ChunkFraming

/**
 * Splits file bytes into bounded chunks. Chunk size is fixed here for determinism in tests;
 * production code should make this adaptive per PRD §10 "Battery and thermal".
 */
class Chunker(private val chunkSizeBytes: Int = 64 * 1024) {
    fun chunkCount(totalBytes: Long): Long =
        if (totalBytes == 0L) 0 else (totalBytes + chunkSizeBytes - 1) / chunkSizeBytes

    fun chunksOf(data: ByteArray): List<ByteArray> =
        data.toList().chunked(chunkSizeBytes).map { it.toByteArray() }
}

/** One verified, on-the-wire unit. [chunkHash] is what a resume index keys off of. */
data class TransferredChunk(
    val fileId: String,
    val chunkIndex: Long,
    val chunkHash: String,
    val encrypted: EncryptedChunk
)

/** Local stand-in for kotlin.Result (avoids the experimental-API opt-in on this toolchain). */
sealed class Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>()
    data class Err(val error: Exception) : Outcome<Nothing>()

    val isSuccess: Boolean get() = this is Ok
    fun getOrNull(): T? = (this as? Ok)?.value
}

sealed class ChunkResult {
    data class Accepted(val chunkIndex: Long) : ChunkResult()
    data class Rejected(val chunkIndex: Long, val reason: String) : ChunkResult()
    data class AlreadyHave(val chunkIndex: Long) : ChunkResult()
}

/**
 * FR-07/FR-08/FR-09: resumable, verified, atomic-publish transfer of one file.
 * Deliberately holds no Android/File I/O — a real implementation swaps the in-memory
 * `receivedChunks` map for the Room-backed resume table and the in-memory `assembled`
 * buffer for the SAF "app cache -> atomic rename into destination" pipeline.
 */
class ResumableFileReceiver(
    private val fileId: String,
    private val sessionId: String,
    private val manifestVersion: Int,
    private val sessionKey: ByteArray,
    private val expectedSha256: String,
    private val expectedChunkCount: Long,
    private val maxRetriesPerChunk: Int = 3
) {
    private val receivedChunks = LinkedHashMap<Long, ByteArray>() // chunkIndex -> plaintext
    private val retryCounts = HashMap<Long, Int>()

    val bytesReceived: Long get() = receivedChunks.values.map { it.size.toLong() }.sum()
    val isComplete: Boolean get() = receivedChunks.size.toLong() == expectedChunkCount

    /** Idempotent: re-submitting an already-verified chunk index is a no-op (dedup, FR-08). */
    fun submit(chunkIndex: Long, encrypted: EncryptedChunk): ChunkResult {
        if (receivedChunks.containsKey(chunkIndex)) return ChunkResult.AlreadyHave(chunkIndex)

        val aad = ChunkFraming.associatedData(sessionId, fileId, chunkIndex, manifestVersion)
        return try {
            val plaintext = Crypto.decryptChunk(sessionKey, encrypted, aad)
            receivedChunks[chunkIndex] = plaintext
            ChunkResult.Accepted(chunkIndex)
        } catch (e: Exception) {
            val retries = retryCounts.getOrDefault(chunkIndex, 0) + 1
            retryCounts[chunkIndex] = retries
            if (retries > maxRetriesPerChunk) {
                ChunkResult.Rejected(chunkIndex, "auth failed after $retries attempts: ${e.message}")
            } else {
                ChunkResult.Rejected(chunkIndex, "auth failed, retry $retries/$maxRetriesPerChunk")
            }
        }
    }

    /** Which chunk indices are still missing — what a reconnect asks the sender to resend. */
    fun missingChunkIndices(): List<Long> =
        (0 until expectedChunkCount).filterNot { receivedChunks.containsKey(it) }

    /**
     * PRD FR-09: assembling + hash-checking happens here, in an app-controlled temporary
     * buffer, and the caller only gets bytes back — and only once — after verification passes.
     * A real implementation writes this to the SAF temp area and atomically renames it.
     */
    fun assembleAndVerify(): Outcome<ByteArray> {
        if (!isComplete) return Outcome.Err(IllegalStateException("missing chunks: ${missingChunkIndices()}"))
        val assembled = receivedChunks.entries.sortedBy { it.key }
            .fold(ByteArray(0)) { acc, entry -> acc + entry.value }
        val actualSha256 = Crypto.sha256Hex(assembled)
        return if (actualSha256 == expectedSha256) {
            Outcome.Ok(assembled)
        } else {
            Outcome.Err(SecurityException("SHA-256 mismatch: expected $expectedSha256 got $actualSha256"))
        }
    }
}

/** Sender-side counterpart: encrypts and hands out chunks in order, supports resume-from-index. */
class ResumableFileSender(
    private val fileId: String,
    private val sessionId: String,
    private val manifestVersion: Int,
    private val sessionKey: ByteArray,
    plaintext: ByteArray,
    chunkSizeBytes: Int = 64 * 1024
) {
    private val chunks: List<ByteArray> = Chunker(chunkSizeBytes).chunksOf(plaintext)
    val chunkCount: Long get() = chunks.size.toLong()

    /** [resumeFromIndicesAlreadyOnPeer] lets a reconnect skip chunks the receiver already verified. */
    fun encryptedChunksFrom(resumeFromIndicesAlreadyOnPeer: Set<Long> = emptySet()): List<Pair<Long, EncryptedChunk>> =
        chunks.indices.filterNot { it.toLong() in resumeFromIndicesAlreadyOnPeer }.map { index ->
            val aad = ChunkFraming.associatedData(sessionId, fileId, index.toLong(), manifestVersion)
            index.toLong() to Crypto.encryptChunk(sessionKey, chunks[index], aad)
        }
}

fun sha256Of(bytes: ByteArray): String = Crypto.sha256Hex(bytes)
fun FileEntry.matchesHashOf(bytes: ByteArray): Boolean = sha256 == sha256Of(bytes)
