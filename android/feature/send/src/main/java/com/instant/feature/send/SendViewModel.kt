package com.instant.feature.send

import androidx.lifecycle.ViewModel
import com.instant.core.model.FileEntry
import com.instant.core.model.Manifest
import com.instant.core.model.TransferState
import com.instant.core.model.TransferStateMachine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * PRD §4 "Send files"/"Send folders" + §8 "File selection": shows count/size/type breakdown
 * from whatever SafFileSource already hashed, lets the user remove items, then hands the
 * resulting Manifest to the paired session. Picker invocation itself is an Activity-result
 * contract wired in MainActivity, not in this ViewModel (kept platform-call-free for testing).
 */
@HiltViewModel
class SendViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow<SendUiState>(SendUiState.Empty)
    val uiState: StateFlow<SendUiState> = _uiState.asStateFlow()

    private var currentState: TransferState = TransferState.Idle
    private val selected = mutableListOf<FileEntry>()

    fun onFilesPicked(entries: List<FileEntry>) {
        selected.clear()
        selected.addAll(entries)
        publishReview()
    }

    fun remove(entry: FileEntry) {
        selected.remove(entry)
        publishReview()
    }

    private fun publishReview() {
        _uiState.value = if (selected.isEmpty()) {
            SendUiState.Empty
        } else {
            val byType = selected.groupingBy { it.mimeType.substringBefore('/') }.eachCount()
            SendUiState.Review(
                files = selected.toList(),
                totalBytes = selected.map { it.sizeBytes }.sum(),
                typeBreakdown = byType
            )
        }
    }

    fun buildManifest(sessionId: String, manifestVersion: Int = 1): Manifest? =
        if (selected.isEmpty()) null else Manifest(manifestVersion, sessionId, selected.toList())

    private fun transitionTo(next: TransferState) {
        check(TransferStateMachine.canTransition(currentState, next)) {
            "illegal transition ${currentState::class.simpleName} -> ${next::class.simpleName}"
        }
        currentState = next
    }
}

sealed class SendUiState {
    object Empty : SendUiState()
    data class Review(val files: List<FileEntry>, val totalBytes: Long, val typeBreakdown: Map<String, Int>) : SendUiState()
}
