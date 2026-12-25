package com.aura.music.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/** Alto de la barra y del mini reproductor cuando están encogidos en una sola fila. */
val DockCompactHeight = 54.dp
private val DockMargin = 12.dp
private val DockGap = 8.dp

/**
 * Encoge la barra inferior al bajar por una lista y la devuelve al subir, como en iPhone. Hace
 * falta recorrer un poco en la misma dirección, para que un temblor del dedo no la haga saltar.
 */
class DockState(private val thresholdPx: Float) : NestedScrollConnection {
    var compact by mutableStateOf(false)
        private set
    private var travelled = 0f

    fun expand() { compact = false; travelled = 0f }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val dy = consumed.y // negativo: la lista baja
        if (dy != 0f) {
            travelled = if (travelled * dy < 0f) dy else travelled + dy
            if (travelled < -thresholdPx) compact = true else if (travelled > thresholdPx) compact = false
        }
        return Offset.Zero
    }
}

@Composable
fun rememberDockState(): DockState {
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    return remember(threshold) { DockState(threshold) }
}

/** 0 = barra normal, 1 = encogida. */
@Composable
fun DockState.animatedCollapse(): State<Float> =
    animateFloatAsState(if (compact) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 380f), label = "dock")

/**
 * Coloca el mini reproductor y la barra: uno encima de la otra o, encogidos, en la misma fila con
 * la barra hecha un círculo a la izquierda. [collapse] se lee al medir, sin recomponer la pantalla.
 */
@Composable
fun BottomDock(collapse: State<Float>, mini: @Composable () -> Unit, nav: @Composable () -> Unit) {
    Layout(contents = listOf(mini, nav)) { (miniMeasurables, navMeasurables), constraints ->
        val c = collapse.value.coerceIn(0f, 1f)
        val width = constraints.maxWidth
        val margin = DockMargin.roundToPx()
        val gap = DockGap.roundToPx()
        val navBar = navMeasurables.first().measure(Constraints())
        val miniX = lerp(margin.toFloat(), (margin + DockCompactHeight.roundToPx() + gap).toFloat(), c).roundToInt()
        val miniPlayer = miniMeasurables.firstOrNull()
            ?.measure(Constraints.fixedWidth((width - miniX - margin).coerceAtLeast(0)))
        val miniHeight = miniPlayer?.height ?: 0
        // Cuánto sube el mini sobre la barra. Con c² baja al final, cuando la barra ya se apartó.
        val rise = ((navBar.height + gap) * (1f - c * c)).roundToInt()
        val height = maxOf(navBar.height, if (miniHeight == 0) 0 else miniHeight + rise) + gap
        layout(width, height) {
            navBar.place(lerp((width - navBar.width) / 2f, margin.toFloat(), c).roundToInt(), height - gap - navBar.height)
            miniPlayer?.place(miniX, height - gap - miniHeight - rise)
        }
    }
}

/** Reduce el sitio que ocupa el elemento (y lo desvanece) según [gone]: 0 = entero, 1 = nada. */
fun Modifier.shrinkAway(gone: Float, horizontal: Boolean = false): Modifier =
    alpha((1f - gone * 1.6f).coerceIn(0f, 1f)).layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val w = if (horizontal) (placeable.width * (1f - gone)).roundToInt() else placeable.width
        val h = if (horizontal) placeable.height else (placeable.height * (1f - gone)).roundToInt()
        layout(w, h) { placeable.place(0, 0) }
    }
