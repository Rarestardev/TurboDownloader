package com.rarestardev.sample.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rarestardev.sample.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDownloadSheet(
    chunkCount: Int,
    onDismiss: () -> Unit,
    onStartNow: (url: String, fileName: String?) -> Unit,
    onAddToQueue: (url: String, fileName: String?) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun parsedName(): String? = fileName.trim().takeIf { it.isNotEmpty() }

    fun requireUrl(): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            onMessage(context.getString(R.string.add_url_required))
            return null
        }
        return trimmed
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.add_download),
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.add_url_label)) },
                placeholder = { Text(stringResource(R.string.add_url_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next
                ),
                trailingIcon = {
                    IconButton(
                        onClick = {
                            val pasted = clipboardText(context)
                            if (pasted.isNullOrEmpty()) {
                                onMessage(context.getString(R.string.add_clipboard_empty))
                            } else {
                                url = pasted
                            }
                        }
                    ) {
                        Icon(
                            Icons.Default.ContentPaste,
                            contentDescription = stringResource(R.string.add_paste)
                        )
                    }
                }
            )
            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.add_file_name_label)) },
                singleLine = true
            )
            Text(
                text = stringResource(R.string.add_chunks_label, chunkCount),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.add_chunks_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { requireUrl()?.let { onAddToQueue(it, parsedName()) } },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.add_to_queue))
                }
                Button(
                    onClick = { requireUrl()?.let { onStartNow(it, parsedName()) } },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.add_start_now))
                }
            }
        }
    }
}