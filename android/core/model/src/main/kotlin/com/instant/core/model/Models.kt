package com.instant.core.model

/**
 * Pure domain models for Instant. No Android, no I/O — safe to unit test on plain JVM
 * and safe to share between the app module and any future non-Android client.
 */

/** One file (or folder entry) the sender wants to move, before it becomes part of a Manifest. */
data class FileEntry(
    val relativePath: String,   // e.g. "Trip2026/IMG_001.jpg" — preserves folder hierarchy
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String          // hex digest, computed by the sender before negotiation
)

/** The signed description of everything in a transfer, agreed before any payload moves (FR-06). */
data class Manifest(
    val manifestVersion: Int,
    val sessionId: String,
    val files: List<FileEntry>,
    val totalBytes: Long = files.map { it.sizeBytes }.sum()
) {
    init {
        require(manifestVersion > 0) { "manifestVersion must be positive" }
        require(files.isNotEmpty()) { "manifest must describe at least one file" }
    }
}

data class DeviceInfo(
    val deviceId: String,       // ephemeral per-session id, never a persistent hardware id
    val displayName: String
)

/** FR-05: unknown/risky file types must be flagged to the receiver before acceptance. */
fun FileEntry.isRiskyType(): Boolean =
    mimeType in setOf(
        "application/vnd.android.package-archive", // .apk
        "application/x-sh",
        "application/x-executable"
    )

/**
 * State model from PRD §7 "State model". Sealed so the UI layer gets exhaustive `when`
 * handling and so illegal states (e.g. Verifying before Transferring) can't be represented.
 */
sealed class TransferState {
    object Idle : TransferState()
    data class Pairing(val deviceId: String) : TransferState()
    data class AwaitingApproval(val manifest: Manifest, val fromDevice: DeviceInfo) : TransferState()
    data class Transferring(val manifest: Manifest, val bytesSent: Long) : TransferState()
    data class PausedOrReconnecting(val manifest: Manifest, val bytesSent: Long, val reason: String) : TransferState()
    data class Verifying(val manifest: Manifest) : TransferState()
    data class Complete(val manifest: Manifest, val elapsedMillis: Long) : TransferState()
    data class Failed(val manifest: Manifest?, val reason: String, val recoverable: Boolean) : TransferState()
}

/** Legal transitions per the PRD state table — enforced centrally so no screen can skip a step. */
object TransferStateMachine {
    fun canTransition(from: TransferState, to: TransferState): Boolean = when (from) {
        is TransferState.Idle -> to is TransferState.Pairing
        is TransferState.Pairing -> to is TransferState.AwaitingApproval || to is TransferState.Failed || to is TransferState.Idle
        is TransferState.AwaitingApproval -> to is TransferState.Transferring || to is TransferState.Idle || to is TransferState.Failed
        is TransferState.Transferring -> to is TransferState.PausedOrReconnecting || to is TransferState.Verifying || to is TransferState.Failed
        is TransferState.PausedOrReconnecting -> to is TransferState.Transferring || to is TransferState.Failed || to is TransferState.Idle
        is TransferState.Verifying -> to is TransferState.Complete || to is TransferState.Failed
        is TransferState.Complete -> to is TransferState.Idle
        is TransferState.Failed -> to is TransferState.Idle || to is TransferState.Pairing
    }
}
