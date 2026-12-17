package com.aura.music.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.player.SleepTimer
import kotlinx.coroutines.delay

/** Minutos que faltan (redondeando hacia arriba), actualizándose solo. */
@Composable
fun rememberSleepMinutesLeft(state: SleepTimer.State): Long? {
    if (state !is SleepTimer.State.At) return null
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) {
        while (true) {
            now = System.currentTimeMillis()
            delay(10_000)
        }
    }
    return ((state.endsAt - now + 59_999) / 60_000).coerceAtLeast(0)
}

@Composable
fun SleepTimerDialog(
    state: SleepTimer.State,
    onStart: (Int) -> Unit,
    onEndOfSong: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val left = rememberSleepMinutesLeft(state)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sleep_title)) },
        text = {
            Column {
                when {
                    left != null -> Text(stringResource(R.string.sleep_active, left), color = MaterialTheme.colorScheme.primary)
                    state == SleepTimer.State.EndOfSong -> Text(stringResource(R.string.sleep_active_end), color = MaterialTheme.colorScheme.primary)
                }
                listOf(15, 30, 45, 60, 90).forEach { m ->
                    Option(stringResource(R.string.sleep_minutes, m)) { onStart(m); onDismiss() }
                }
                Option(stringResource(R.string.sleep_end_of_song)) { onEndOfSong(); onDismiss() }
            }
        },
        confirmButton = {
            if (state != SleepTimer.State.Off) {
                TextButton(onClick = { onCancel(); onDismiss() }) { Text(stringResource(R.string.sleep_off)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Option(text: String, onClick: () -> Unit) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
)
