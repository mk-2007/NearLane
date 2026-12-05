package com.instant.feature.send

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/** PRD §8 "File selection": native picker (invoked from MainActivity), count, size, type breakdown, remove controls. */
@Composable
fun SendScreen(onPickFiles: () -> Unit, viewModel: SendViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        when (val current = state) {
            is SendUiState.Empty -> {
                Text("Choose what to send", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onPickFiles) { Text("Select files or folder") }
            }

            is SendUiState.Review -> {
                Text(
                    "${current.files.size} items • ${current.totalBytes / 1_000_000} MB",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(current.typeBreakdown.entries.joinToString(" · ") { "${it.value} ${it.key}" })
                Spacer(Modifier.height(12.dp))
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(current.files) { file ->
                        Column {
                            Text(file.relativePath)
                            TextButton(onClick = { viewModel.remove(file) }) { Text("Remove") }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = { /* proceed to pairing screen with buildManifest(sessionId) */ }) {
                    Text("Continue")
                }
            }
        }
    }
}
