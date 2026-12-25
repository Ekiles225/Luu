package com.aura.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Muelle común a todas las animaciones del reproductor: rápido y sin rebote exagerado. */
fun <T> auraSpring() = spring<T>(dampingRatio = 0.86f, stiffness = 420f)

/** Muelle de abrir y cerrar pantallas, como en iPhone: arranca rápido y se posa sin rebotar. */
fun <T> pushSpring(visibilityThreshold: T? = null) =
    spring(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = visibilityThreshold)

/** Cuánto se corre hacia la izquierda la pantalla que queda debajo al abrir otra encima. */
const val PUSH_PARALLAX = 0.28f

/** Cuánta luz conserva esa pantalla de debajo. */
const val PUSH_DIM = 0.45f

/** Clic que además hunde un poco el elemento mientras se presiona. */
@Composable
fun Modifier.pressClickable(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "press")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(interactionSource = interaction, indication = ripple(), onLongClick = onLongClick, onClick = onClick)
}

/**
 * Estado de la hoja del reproductor: 0 = mini reproductor, 1 = reproductor completo.
 * Sigue al dedo y al soltar se va al estado más cercano, o al que indique un gesto rápido.
 */
class PlayerSheetState(
    val progress: Animatable<Float, AnimationVector1D>,
    private val scope: CoroutineScope,
    private val onSettled: (expanded: Boolean) -> Unit,
) {
    var heightPx = 1f

    val isExpanded get() = progress.targetValue >= 0.5f

    fun expand() = settle(1f, 0f)
    fun collapse() = settle(0f, 0f)

    // Dónde estaba la hoja al empezar el arrastre: se decide por la dirección del gesto.
    private var dragStart = 0f

    fun dragStarted() { dragStart = progress.value }

    fun dragBy(deltaPx: Float) {
        scope.launch { progress.snapTo((progress.value - deltaPx / heightPx).coerceIn(0f, 1f)) }
    }

    /** [velocity] en px/s, positiva hacia abajo. */
    fun release(velocity: Float) {
        val target = when {
            velocity < -FLING -> 1f
            velocity > FLING -> 0f
            // Basta con mover la hoja un 15 % en una dirección para que termine el recorrido.
            progress.value - dragStart > THRESHOLD -> 1f
            dragStart - progress.value > THRESHOLD -> 0f
            else -> if (dragStart > 0.5f) 1f else 0f
        }
        settle(target, -velocity / heightPx)
    }

    private fun settle(target: Float, velocity: Float) {
        onSettled(target == 1f)
        scope.launch { progress.animateTo(target, auraSpring(), initialVelocity = velocity) }
    }

    private companion object {
        const val FLING = 1200f
        const val THRESHOLD = 0.15f
    }
}

@Composable
fun rememberPlayerSheetState(expanded: Boolean, onSettled: (Boolean) -> Unit): PlayerSheetState {
    val scope = rememberCoroutineScope()
    return remember {
        // Límites 0..1: el muelle no puede pasarse de "abierto" ni de "cerrado" (un valor fuera
        // de rango daba esquinas negativas y cerraba la app).
        val progress = Animatable(if (expanded) 1f else 0f).apply { updateBounds(0f, 1f) }
        PlayerSheetState(progress, scope, onSettled)
    }
}

/** Arrastre vertical que mueve la hoja del reproductor. */
@Composable
fun Modifier.sheetDrag(sheet: PlayerSheetState): Modifier = draggable(
    orientation = Orientation.Vertical,
    state = rememberDraggableState { sheet.dragBy(it) },
    onDragStarted = { sheet.dragStarted() },
    onDragStopped = { sheet.release(it) },
)

/** Atenúa el gesto cuando no hay a dónde ir (p. ej. no hay canción siguiente). */
fun rubberBand(offset: Float, limit: Float): Float = if (abs(offset) <= limit) offset else offset / 3f
