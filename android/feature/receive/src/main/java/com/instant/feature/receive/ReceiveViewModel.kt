package com.instant.feature.receive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.instant.core.model.DeviceInfo
import com.instant.core.model.Manifest
import com.instant.core.model.TransferState
import com.instant.core.model.TransferStateMachine
import com.instant.core.model.isRiskyType
import com.instant.core.transfer.ChunkResult
import com.instant.core.transfer.ResumableFileReceiver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * PRD FR-04/FR-05/FR-09/FR-10: nothing is written to user-visible storage until the user
 * explicitly accepts; risky file types are flagged before that decision; the UI always has an
 * honest current state (connecting/awaiting/transferring/paused/verifying/complete/failed).
 */
@HiltViewModel
class ReceiveViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow<ReceiveUiState>(ReceiveUiState.Idle)
    val uiState: StateFlow<ReceiveUiState> = _uiState.asStateFlow()

    private var currentState: TransferState = TransferState.Idle
    private val receivers = mutableMapOf<String, ResumableFileReceiver>()

    fun onIncomingRequest(manifest: Manifest, fromDevice: DeviceInfo) {
        transitionTo(TransferState.AwaitingApproval(manifest, fromDevice))
        val riskyFiles = manifest.files.filter { it.isRiskyType() }
        _uiState.value = ReceiveUiState.AwaitingApproval(manifest, fromDevice, riskyFiles.map { it.relativePath })
    }

    fun accept(manifest: Manifest, sessionId: String, sessionKey: ByteArray) {
        transitionTo(TransferState.Transferring(manifest, bytesSent = 0))
        manifest.files.forEach { file ->
            receivers[file.relativePath] = ResumableFileReceiver(
                fileId = file.relativePath,
                sessionId = sessionId,
                manifestVersion = manifest.manifestVersion,
                sessionKey = sessionKey,
                expectedSha256 = file.sha256,
                expectedChunkCount = com.instant.core.transfer.Chunker().chunkCount(file.sizeBytes)
            )
        }
        _uiState.value = ReceiveUiState.Transferring(manifest, bytesReceived = 0)
    }

    fun decline() {
        transitionTo(TransferState.Idle)
        _uiState.value = ReceiveUiState.Idle
    }

    fun onChunkArrived(fileId: String, chunkIndex: Long, encrypted: com.instant.core.crypto.EncryptedChunk) {
        val receiver = receivers[fileId] ?: return
        when (val result = receiver.submit(chunkIndex, encrypted)) {
            is ChunkResult.Rejected -> {
                _uiState.value = ReceiveUiState.Failed("A data chunk failed verification: ${result.reason}")
            }
            else -> {
                val totalReceived = receivers.values.sumOfBytesReceived()
                _uiState.value = ReceiveUiState.Transferring(currentManifest(), totalReceived)
                if (receivers.values.all { it.isComplete }) verifyAndCommit()
            }
        }
    }

    private fun verifyAndCommit() {
        val manifest = currentManifest()
        transitionTo(TransferState.Verifying(manifest))
        _uiState.value = ReceiveUiState.Verifying
        viewModelScope.launch {
            val allVerified = receivers.values.all { it.assembleAndVerify().isSuccess }
            if (allVerified) {
                // Atomic publish into the user-chosen destination happens here via SafFileSource
                // in the real data-layer wiring; omitted from this sample (see data/README.md).
                transitionTo(TransferState.Complete(manifest, elapsedMillis = 0))
                _uiState.value = ReceiveUiState.Complete
            } else {
                transitionTo(TransferState.Failed(manifest, "integrity check failed", recoverable = true))
                _uiState.value = ReceiveUiState.Failed("Verification failed — no partial file was saved.")
            }
        }
    }

    private fun currentManifest(): Manifest = (currentState as? TransferState.Transferring)?.manifest
        ?: (currentState as? TransferState.Verifying)?.manifest
        ?: error("no active manifest")

    private fun transitionTo(next: TransferState) {
        check(TransferStateMachine.canTransition(currentState, next)) {
            "illegal transition ${currentState::class.simpleName} -> ${next::class.simpleName}"
        }
        currentState = next
    }
}

private fun Collection<ResumableFileReceiver>.sumOfBytesReceived(): Long = map { it.bytesReceived }.sum()

sealed class ReceiveUiState {
    object Idle : ReceiveUiState()
    data class AwaitingApproval(val manifest: Manifest, val fromDevice: DeviceInfo, val riskyFiles: List<String>) : ReceiveUiState()
    data class Transferring(val manifest: Manifest, val bytesReceived: Long) : ReceiveUiState()
    object Verifying : ReceiveUiState()
    object Complete : ReceiveUiState()
    data class Failed(val message: String) : ReceiveUiState()
}
