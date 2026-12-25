package com.aura.music.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.data.ProblemLog

/** Hoja de "Compartir" de Android con un texto (sin ofrecer la propia Luu). */
fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(
        Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java))),
    )
}

private const val NEW_ISSUE = "https://github.com/Ekiles225/Luu/issues/new"
private const val MAX_ISSUE = 4_000 // GitHub rechaza direcciones más largas

/**
 * Reportar un problema: el usuario cuenta qué pasó, ve exactamente qué datos se añaden y elige por
 * dónde mandarlos. También se ofrece al volver a abrir Luu tras un cierre inesperado.
 */
@Composable
fun ReportDialog(vm: MainViewModel) {
    val open by vm.reportOpen.collectAsStateWithLifecycle()
    if (!open) return
    val context = LocalContext.current
    val afterCrash = remember { ProblemLog.hasCrash() }
    val details = remember { ProblemLog.report() }
    var what by rememberSaveable { mutableStateOf("") }
    val label = stringResource(R.string.report_what)
    fun text() = (if (what.isBlank()) "" else "$label\n${what.trim()}\n\n") + details

    AlertDialog(
        onDismissRequest = vm::closeReport,
        icon = { Icon(Icons.Rounded.BugReport, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(if (afterCrash) R.string.report_crash_title else R.string.report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.report_hint), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(what, { what = it }, Modifier.fillMaxWidth(), label = { Text(label) }, minLines = 2, maxLines = 5)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.report_details), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text(
                    details, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.3f)).verticalScroll(rememberScrollState()).padding(10.dp),
                )
                TextButton(onClick = {
                    val uri = NEW_ISSUE.toUri().buildUpon()
                        .appendQueryParameter("title", what.lineSequence().firstOrNull().orEmpty().take(80))
                        .appendQueryParameter("body", text().take(MAX_ISSUE)).build()
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        vm.closeReport()
                    } catch (_: ActivityNotFoundException) { }
                }) { Text(stringResource(R.string.report_github)) }
            }
        },
        confirmButton = {
            Button(
                onClick = { context.shareText(text()); vm.closeReport() },
                colors = ButtonDefaults.buttonColors(contentColor = Color.Black),
            ) { Text(stringResource(R.string.share)) }
        },
        dismissButton = { TextButton(onClick = vm::closeReport) { Text(stringResource(R.string.cancel)) } },
    )
}
