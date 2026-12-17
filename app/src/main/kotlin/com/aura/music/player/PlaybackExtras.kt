package com.aura.music.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Temporizador para dormir. Vive en el proceso (la UI y [PlaybackService] comparten proceso): la
 * UI lo programa y el servicio lo ejecuta, aunque la app se cierre.
 */
object SleepTimer {
    sealed interface State {
        data object Off : State
        /** Se para en [endsAt] (System.currentTimeMillis). */
        data class At(val endsAt: Long) : State
        /** Se para al terminar la canción que suena. */
        data object EndOfSong : State
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()

    fun start(minutes: Int) { _state.value = State.At(System.currentTimeMillis() + minutes * 60_000L) }
    fun endOfSong() { _state.value = State.EndOfSong }
    fun cancel() { _state.value = State.Off }
}

/** Ajustes de sonido guardados (por ahora, el volumen igualado). */
object SoundSettings {
    private const val PREFS = "sound"
    private const val KEY_NORMALIZE = "normalize"
    private val _normalize = MutableStateFlow(true)
    val normalize: StateFlow<Boolean> = _normalize.asStateFlow()
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        _normalize.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NORMALIZE, true)
    }

    fun setNormalize(context: Context, on: Boolean) {
        _normalize.value = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NORMALIZE, on).apply()
    }
}
