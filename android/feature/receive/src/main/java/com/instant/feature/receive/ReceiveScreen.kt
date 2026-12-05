package com.instant.feature.receive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/** PRD §8 "Incoming request" + "Transfer" rows, and FR-05's explicit risk warning. */
@Composable
fun ReceiveScreen(viewModel: ReceiveViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        when (val current = state) {
            is ReceiveUiState.Idle -> Text("Waiting to receive…", style = MaterialTheme.typography.headlineSmall)

            is ReceiveUiState.AwaitingApproval -> {
                Text("Incoming transfer", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text("From ${current.fromDevice.displayName}")
                Text("${current.manifest.files.size} files • ${current.manifest.totalBytes / 1_000_000} MB")
                if (current.riskyFiles.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "⚠ Contains ${current.riskyFiles.size} file(s) that can run code on this device. " +
                            "Only accept from someone you trust.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(24.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    OutlinedButton(onClick = { viewModel.decline() }) { Text("Decline") }
                    Button(
                        onClick = { /* accept(...) wired with sessionId/sessionKey from PairingViewModel */ },
                        colors = ButtonDefaults.buttonColors()
                    ) { Text("Accept") }
                }
            }

            is ReceiveUiState.Transferring -> {
                val progress = if (current.manifest.totalBytes == 0L) 0f
                    else (current.bytesReceived.toFloat() / current.manifest.totalBytes.toFloat()).coerceIn(0f, 1f)
                Text("Receiving…", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }

            is ReceiveUiState.Verifying ->
                Text("Verifying files…", style = MaterialTheme.typography.headlineSmall)

            is ReceiveUiState.Complete ->
                Text("Verified transfer complete", style = MaterialTheme.typography.headlineSmall)

            is ReceiveUiState.Failed -> Column(horizontalAlignment = Alignment.Start) {
                Text("Something went wrong", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(current.message)
            }
        }
    }
}
