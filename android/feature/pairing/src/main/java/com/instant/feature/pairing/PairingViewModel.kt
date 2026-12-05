package com.instant.feature.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.instant.core.model.TransferState
import com.instant.core.model.TransferStateMachine
import com.instant.core.protocol.Invitation
import com.instant.core.protocol.SessionHandshake
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Drives the QR/SAS pairing screen. Deliberately thin: all cryptographic and transcript logic
 * lives in the already-smoke-tested :core:protocol / :core:crypto modules — this class only
 * turns those results into UI-observable state and enforces the PRD state model on transitions.
 */
@HiltViewModel
class PairingViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow<PairingUiState>(PairingUiState.Idle)
    val uiState: StateFlow<PairingUiState> = _uiState.asStateFlow()

    private var handshake: SessionHandshake? = null
    private var currentState: TransferState = TransferState.Idle

    fun startAsSender() {
        val session = SessionHandshake.start()
        handshake = session
        val invitation = session.buildInvitation(System.currentTimeMillis())
        transitionTo(TransferState.Pairing(session.sessionId))
        _uiState.value = PairingUiState.ShowingQr(invitation)
    }

    fun startAsReceiver(scannedInvitation: Invitation) {
        if (scannedInvitation.isExpired(System.currentTimeMillis())) {
            _uiState.value = PairingUiState.Error("This invitation has expired. Ask the sender for a new code.")
            return
        }
        val session = SessionHandshake.start(sessionId = scannedInvitation.sessionId)
        handshake = session
        transitionTo(TransferState.Pairing(session.sessionId))
        val sas = session.completeWithPeer(scannedInvitation.publicKeyEncoded)
        _uiState.value = PairingUiState.AwaitingSasConfirmation(sas)
    }

    /** Called once the sender side also receives the receiver's public key (out of band, e.g. BLE/WFD control channel). */
    fun completeSenderHandshake(receiverPublicKeyEncoded: ByteArray) {
        val session = handshake ?: return
        val sas = session.completeWithPeer(receiverPublicKeyEncoded)
        _uiState.value = PairingUiState.AwaitingSasConfirmation(sas)
    }

    /** FR-03: both users must explicitly confirm the matching SAS before any payload moves. */
    fun confirmSasMatches() {
        val session = handshake ?: return
        viewModelScope.launch {
            val sessionKey = session.sessionKey()
            _uiState.value = PairingUiState.Paired(session.sessionId, sessionKey)
        }
    }

    fun sasDidNotMatch() {
        _uiState.value = PairingUiState.Error(
            "Safety codes didn't match. For your protection, this connection was not trusted."
        )
        handshake = null
    }

    private fun transitionTo(next: TransferState) {
        check(TransferStateMachine.canTransition(currentState, next)) {
            "illegal transition ${currentState::class.simpleName} -> ${next::class.simpleName}"
        }
        currentState = next
    }
}

sealed class PairingUiState {
    object Idle : PairingUiState()
    data class ShowingQr(val invitation: Invitation) : PairingUiState()
    data class AwaitingSasConfirmation(val sas: String) : PairingUiState()
    data class Paired(val sessionId: String, val sessionKey: ByteArray) : PairingUiState()
    data class Error(val message: String) : PairingUiState()
}
