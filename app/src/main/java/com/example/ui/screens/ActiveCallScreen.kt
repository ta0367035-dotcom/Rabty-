package com.example.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.RabtaViewModel

// Internet calling is not implemented yet; show the truth instead of a fake call UI.
@Composable
fun ActiveCallScreen(viewModel: RabtaViewModel) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Internet call coming soon. Use SIM call for now.",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp)
        )
    }
}
