package com.instant.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.instant.app.R

/**
 * PRD §8 "Home": "Two large equal actions: Send and Receive." No third competing action,
 * no upsell, no forced account — just the two verbs the whole product promise rests on.
 */
@Composable
fun HomeScreen(onSend: () -> Unit, onReceive: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall)
        Text(
            "Private, direct file transfer — no internet, no account.",
            style = MaterialTheme.typography.bodyMedium
        )
        Column(modifier = Modifier.fillMaxWidth().padding(top = 48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onSend, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text("Send", style = MaterialTheme.typography.titleLarge)
            }
            Button(onClick = onReceive, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text("Receive", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}
