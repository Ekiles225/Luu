package com.aura.music.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R

/** Aviso de versión nueva: qué trae, y un botón que la descarga y abre el instalador. */
@Composable
fun UpdateDialog(vm: MainViewModel) {
    val state by vm.update.collectAsStateWithLifecycle()
    val s = state ?: return
    val downloading = s is UpdateState.Downloading

    AlertDialog(
        onDismissRequest = { if (!downloading) vm.postponeUpdate() },
        properties = DialogProperties(dismissOnClickOutside = !downloading),
        icon = { Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column {
                Text(stringResource(R.string.update_version, s.update.version), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                val notes = cleanNotes(s.update.notes)
                if (notes.isNotBlank()) {
                    Text(
                        notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                when (s) {
                    is UpdateState.Downloading -> {
                        LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.update_downloading, (s.progress * 100).toInt()), style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateState.Failed -> Text(stringResource(R.string.update_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    is UpdateState.Available -> Text(stringResource(R.string.update_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = vm::startUpdate,
                enabled = !downloading,
                colors = ButtonDefaults.buttonColors(contentColor = Color.Black),
            ) { Text(stringResource(if (s is UpdateState.Failed) R.string.update_retry else R.string.update_now)) }
        },
        dismissButton = {
            if (!downloading) TextButton(onClick = vm::postponeUpdate) { Text(stringResource(R.string.update_later)) }
        },
    )
}

/** Las notas de GitHub vienen en Markdown: se quitan almohadillas, asteriscos y la parte de "cómo instalar". */
private fun cleanNotes(markdown: String): String =
    markdown.substringBefore("### 📲")
        .lines()
        .map { it.replace(Regex("^#+\\s*"), "").replace("**", "").replace(Regex("^- "), "• ") }
        .joinToString("\n")
        .trim()
