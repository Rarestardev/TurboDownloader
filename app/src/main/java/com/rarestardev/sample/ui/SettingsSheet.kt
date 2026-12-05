package com.rarestardev.sample.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rarestardev.sample.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    maxConcurrent: Int,
    chunkCount: Int,
    notificationsGranted: Boolean,
    onMaxConcurrentChange: (Int) -> Unit,
    onRequestNotifications: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.settings_concurrent_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.settings_concurrent_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..5).forEach { count ->
                    FilterChip(
                        selected = count == maxConcurrent,
                        onClick = { onMaxConcurrentChange(count) },
                        label = { Text(count.toString()) }
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_chunks_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.add_chunks_label, chunkCount),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.settings_notifications_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(
                    if (notificationsGranted) {
                        R.string.settings_notifications_granted
                    } else {
                        R.string.settings_notifications_needed
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!notificationsGranted) {
                TextButton(onClick = onRequestNotifications) {
                    Text(stringResource(R.string.settings_notifications_request))
                }
            }
        }
    }
}