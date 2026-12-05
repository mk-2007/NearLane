package com.instant.feature.pairing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/**
 * PRD §8 "Device trust": friendly device name, short safety code, explicit confirmation —
 * never imply trust just because a device is nearby. Two large, unambiguous buttons for the
 * SAS decision; no default/pre-selected action (accessible calm, no dark patterns).
 */
@Composable
fun PairingScreen(viewModel: PairingViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when (val current = state) {
            is PairingUiState.Idle -> {
                Text("Ready to pair", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { viewModel.startAsSender() }) { Text("Show my code") }
            }

            is PairingUiState.ShowingQr -> {
                Text("Show this to the other device", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                // QR rendering itself (ZXing or similar) is a leaf detail deliberately left out
                // of this architecture sample — see feature/pairing/README.md.
                Text(
                    "Session ${current.invitation.sessionId.take(8)}… • expires in 120s",
                    modifier = Modifier.semantics { contentDescription = "Pairing code, expires in two minutes" }
                )
            }

            is PairingUiState.AwaitingSasConfirmation -> {
                Text("Confirm this matches the other phone", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Text(
                    current.sas,
                    style = MaterialTheme.typography.displayMedium,
                    modifier = Modifier.semantics { contentDescription = "Safety code ${current.sas.toCharArray().joinToString(" ")}" }
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = { viewModel.confirmSasMatches() }) { Text("Yes, it matches") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { viewModel.sasDidNotMatch() }) { Text("It doesn't match") }
            }

            is PairingUiState.Paired -> {
                Text("Devices verified", style = MaterialTheme.typography.headlineSmall)
            }

            is PairingUiState.Error -> {
                Text(current.message, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { viewModel.startAsSender() }) { Text("Try again") }
            }
        }
    }
}
