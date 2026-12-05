package com.instant.core.smoketest

import com.instant.core.crypto.EncryptedChunk
import com.instant.core.model.FileEntry
import com.instant.core.model.Manifest
import com.instant.core.model.TransferState
import com.instant.core.model.TransferStateMachine
import com.instant.core.protocol.ManifestSigner
import com.instant.core.protocol.SessionHandshake
import com.instant.core.transfer.ChunkResult
import com.instant.core.transfer.ResumableFileReceiver
import com.instant.core.transfer.ResumableFileSender
import com.instant.core.transfer.sha256Of
import kotlin.system.exitProcess

private var passed = 0
private var failed = 0
private val failures = mutableListOf<String>()

private fun check(name: String, condition: Boolean) {
    if (condition) {
        passed++
        println("  PASS  $name")
    } else {
        failed++
        failures += name
        println("  FAIL  $name")
    }
}

/** Scenario 1: full happy-path pairing — two independent handshakes must derive the same SAS. */
private fun testHandshakeAndSasAgreement() {
    println("[1] Handshake + SAS agreement")
    val sender = SessionHandshake.start()
    val receiver = SessionHandshake.start(sessionId = sender.sessionId) // shared session id from QR

    val invitation = sender.buildInvitation(nowEpochMillis = 0L)
    check("invitation not expired at t=0", !invitation.isExpired(0L))
    check("invitation expired after 120s", invitation.isExpired(120_001L))

    val sasOnReceiver = receiver.completeWithPeer(invitation.publicKeyEncoded)
    val sasOnSender = sender.completeWithPeer(receiver.publicKeyEncoded)

    check("both devices derive identical SAS", sasOnSender == sasOnReceiver)
    check("SAS is 6 digits", sasOnSender.length == 6 && sasOnSender.all { it.isDigit() })

    val keyOnSender = sender.sessionKey()
    val keyOnReceiver = receiver.sessionKey()
    check("both devices derive identical session key", keyOnSender.contentEquals(keyOnReceiver))
}

/** Scenario 2: mismatched session id (e.g. attacker's own QR) must NOT produce a usable shared key. */
private fun testWrongSessionCannotForgeSas() {
    println("[2] Wrong session cannot forge SAS")
    val sender = SessionHandshake.start()
    val attacker = SessionHandshake.start() // different sessionId, own keys

    val sasSender = sender.completeWithPeer(attacker.publicKeyEncoded)
    val sasAttacker = attacker.completeWithPeer(sender.publicKeyEncoded)
    // DH agreement still "succeeds" cryptographically (that's how DH works), but since the
    // sessionId differs, the SAS transcripts differ too -> visibly mismatched codes on screen,
    // which is exactly the FR-03 user-facing control this exists for.
    check("different sessionIds -> different SAS shown to users", sasSender != sasAttacker)
}

/** Scenario 3: chunked transfer, verified end to end, with a manifest signature check. */
private fun testEndToEndTransfer() {
    println("[3] End-to-end chunked transfer + manifest signing")
    val sender = SessionHandshake.start()
    val receiver = SessionHandshake.start(sessionId = sender.sessionId)
    receiver.completeWithPeer(sender.publicKeyEncoded)
    sender.completeWithPeer(receiver.publicKeyEncoded)
    val sessionKey = sender.sessionKey()

    val payload = ByteArray(500_000) { (it % 251).toByte() } // ~500KB, several chunks at 64KB
    val fileId = "file-1"
    val entry = FileEntry(
        relativePath = "Trip2026/IMG_001.jpg",
        sizeBytes = payload.size.toLong(),
        mimeType = "image/jpeg",
        sha256 = sha256Of(payload)
    )
    val manifest = Manifest(manifestVersion = 1, sessionId = sender.sessionId, files = listOf(entry))
    val signature = ManifestSigner.sign(manifest, sessionKey)
    check("manifest signature verifies", ManifestSigner.verify(manifest, sessionKey, signature))

    val fileSender = ResumableFileSender(fileId, sender.sessionId, manifest.manifestVersion, sessionKey, payload)
    val fileReceiver = ResumableFileReceiver(
        fileId, sender.sessionId, manifest.manifestVersion, sessionKey,
        expectedSha256 = entry.sha256, expectedChunkCount = fileSender.chunkCount
    )

    var accepted = 0
    fileSender.encryptedChunksFrom().forEach { (index, chunk) ->
        when (fileReceiver.submit(index, chunk)) {
            is ChunkResult.Accepted -> accepted++
            else -> {}
        }
    }
    check("all chunks accepted", accepted.toLong() == fileSender.chunkCount)
    check("receiver reports complete", fileReceiver.isComplete)

    val result = fileReceiver.assembleAndVerify()
    check("assembled file verifies against SHA-256", result.isSuccess && result.getOrNull()!!.contentEquals(payload))
}

/** Scenario 4: FR-07 — interruption after some chunks, resume must skip verified chunks. */
private fun testResumeSkipsVerifiedChunks() {
    println("[4] Resume after interruption skips verified chunks")
    val sender = SessionHandshake.start()
    val receiver = SessionHandshake.start(sessionId = sender.sessionId)
    receiver.completeWithPeer(sender.publicKeyEncoded)
    sender.completeWithPeer(receiver.publicKeyEncoded)
    val sessionKey = sender.sessionKey()

    val payload = ByteArray(300_000) { (it % 97).toByte() }
    val fileId = "file-resume"
    val fileSender = ResumableFileSender(fileId, sender.sessionId, 1, sessionKey, payload)
    val fileReceiver = ResumableFileReceiver(
        fileId, sender.sessionId, 1, sessionKey,
        expectedSha256 = sha256Of(payload), expectedChunkCount = fileSender.chunkCount
    )

    val allChunks = fileSender.encryptedChunksFrom()
    val firstHalf = allChunks.take(allChunks.size / 2)
    firstHalf.forEach { (index, chunk) -> fileReceiver.submit(index, chunk) }

    check("partially transferred, not complete", !fileReceiver.isComplete)
    val missingBefore = fileReceiver.missingChunkIndices().toSet()
    check("missing set excludes already-received chunks",
        firstHalf.none { (index, _) -> index in missingBefore })

    // "Reconnect": sender asks only for missing indices, receiver finishes.
    val resendPlan = fileSender.encryptedChunksFrom(resumeFromIndicesAlreadyOnPeer = allChunks.map { it.first }.toSet() - missingBefore)
    resendPlan.forEach { (index, chunk) -> fileReceiver.submit(index, chunk) }

    check("resume completes the transfer", fileReceiver.isComplete)
    check("resumed file verifies", fileReceiver.assembleAndVerify().isSuccess)

    // Re-submitting an already-verified chunk must be a harmless no-op (dedup).
    val (dupIndex, dupChunk) = firstHalf.first()
    check("re-submitting a verified chunk is AlreadyHave",
        fileReceiver.submit(dupIndex, dupChunk) is ChunkResult.AlreadyHave)
}

/** Scenario 5: tampered ciphertext must be rejected by AEAD auth, not silently accepted. */
private fun testTamperedChunkRejected() {
    println("[5] Tampered chunk rejected by AEAD authentication")
    val sender = SessionHandshake.start()
    val receiver = SessionHandshake.start(sessionId = sender.sessionId)
    receiver.completeWithPeer(sender.publicKeyEncoded)
    sender.completeWithPeer(receiver.publicKeyEncoded)
    val sessionKey = sender.sessionKey()

    val payload = ByteArray(1000) { it.toByte() }
    val fileSender = ResumableFileSender("file-tamper", sender.sessionId, 1, sessionKey, payload)
    val fileReceiver = ResumableFileReceiver(
        "file-tamper", sender.sessionId, 1, sessionKey,
        expectedSha256 = sha256Of(payload), expectedChunkCount = fileSender.chunkCount
    )

    val (index, chunk) = fileSender.encryptedChunksFrom().first()
    val flippedCiphertext = chunk.ciphertext.copyOf()
    flippedCiphertext[0] = (flippedCiphertext[0].toInt() xor 0xFF).toByte()
    val tampered = EncryptedChunk(chunk.nonce, flippedCiphertext)
    val result = fileReceiver.submit(index, tampered)
    check("tampered chunk is rejected, not accepted", result is ChunkResult.Rejected)

    // Same AAD/key but wrong chunk index (misrouted chunk) must also fail — proves AAD binding works.
    val fileReceiver2 = ResumableFileReceiver(
        "file-tamper", sender.sessionId, 1, sessionKey,
        expectedSha256 = sha256Of(payload), expectedChunkCount = fileSender.chunkCount
    )
    val misrouted = fileReceiver2.submit(index + 1, chunk) // valid chunk, wrong index -> AAD mismatch
    check("chunk replayed at wrong index is rejected (AAD binding)", misrouted is ChunkResult.Rejected)
}

/** Scenario 6: the PRD state model — only the documented transitions are legal. */
private fun testStateMachineTransitions() {
    println("[6] Transfer state machine enforces legal transitions only")
    val manifest = Manifest(1, "s1", listOf(FileEntry("a.txt", 10, "text/plain", "0".repeat(64))))
    check("Idle -> Pairing is legal",
        TransferStateMachine.canTransition(TransferState.Idle, TransferState.Pairing("d1")))
    check("Idle -> Transferring is illegal (must go through Pairing/Approval)",
        !TransferStateMachine.canTransition(
            TransferState.Idle,
            TransferState.Transferring(manifest, 0)
        ))
    check("Verifying -> Complete is legal",
        TransferStateMachine.canTransition(TransferState.Verifying(manifest), TransferState.Complete(manifest, 100)))
    check("Verifying -> Transferring is illegal (no going backwards past verification)",
        !TransferStateMachine.canTransition(
            TransferState.Verifying(manifest),
            TransferState.Transferring(manifest, 0)
        ))
}

fun main() {
    println("Instant — core module smoke tests")
    println("==================================")
    testHandshakeAndSasAgreement()
    testWrongSessionCannotForgeSas()
    testEndToEndTransfer()
    testResumeSkipsVerifiedChunks()
    testTamperedChunkRejected()
    testStateMachineTransitions()
    println("==================================")
    println("Result: $passed passed, $failed failed")
    if (failed > 0) {
        println("Failed checks: ${failures.joinToString(", ")}")
        exitProcess(1)
    }
}
