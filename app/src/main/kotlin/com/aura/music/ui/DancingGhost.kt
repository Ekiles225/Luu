package com.aura.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import com.aura.music.player.BeatDetector
import com.aura.music.player.BeatMeter
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Falso cuando otra pantalla tapa las pestañas: lo de debajo puede dejar de animarse. */
val LocalTabsUncovered = staticCompositionLocalOf<() -> Boolean> { { true } }

/**
 * El fantasmita del saludo. Con música da un brinco en cada golpe de graves y se balancea de un
 * lado a otro; en pausa se queda quieto. Al cambiar [mood] cambia la cara y se pone lo que toque.
 */
@Composable
fun DancingGhost(mood: GhostMood, playing: Boolean, accent: Color, tapLabel: String, onTap: () -> Unit, modifier: Modifier = Modifier) {
    // Todo esto se lee solo al dibujar: bailar no recompone nada.
    var hop by remember { mutableFloatStateOf(0f) }
    var sway by remember { mutableFloatStateOf(0f) }
    var shown by remember { mutableStateOf(mood) }
    val prop = remember { Animatable(1f) }
    val uncovered = LocalTabsUncovered.current

    LaunchedEffect(mood) {
        if (mood == shown) return@LaunchedEffect
        prop.animateTo(0f, tween(130))
        shown = mood
        prop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f))
    }

    val dancing = playing || mood == GhostMood.BAILAR
    LaunchedEffect(dancing, playing) {
        if (!dancing) {
            // Se posa con suavidad.
            coroutineScope {
                launch { animate(hop, 0f, animationSpec = tween(250)) { v, _ -> hop = v } }
                launch { animate(sway, 0f, animationSpec = tween(350)) { v, _ -> sway = v } }
            }
            return@LaunchedEffect
        }
        snapshotFlow { uncovered() }.collectLatest { visible ->
            if (!visible) return@collectLatest
            val meter = BeatMeter.shared
            val detector = BeatDetector()
            meter.wanted = playing
            try {
                var last = withFrameNanos { it }
                var side = 1f
                var quiet = 0f // segundos sin golpes
                while (true) {
                    val now = withFrameNanos { it }
                    val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                    last = now
                    val beat = playing && detector.update(meter.bassNow(), dt)
                    quiet = if (beat) 0f else quiet + dt
                    if (beat) { side = -side; hop = 1f } else hop *= exp(-dt / 0.13f)
                    // Sin golpes claros (una balada, una intro) se mece despacio por su cuenta.
                    val target = if (quiet < 1.5f) side else 0.7f * sin(now / 1e9 * PI * 0.9).toFloat()
                    sway += (target - sway) * (1f - exp(-dt / 0.11f))
                }
            } finally {
                meter.wanted = false
            }
        }
    }

    Canvas(
        modifier.clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClickLabel = tapLabel, role = Role.Button, onClick = onTap,
        ),
    ) {
        val unit = size.minDimension / 100f
        withTransform({
            scale(unit, unit, Offset.Zero)
            val feet = Offset(50f, 90f)
            translate(left = sway * 3f, top = -hop * 7f)
            rotate(sway * 7f, feet)
            // Se estira al saltar y se ensancha un poco al caer.
            scale(1f - hop * 0.05f, 1f + hop * 0.07f, feet)
        }) {
            GhostArt.body.forEach { with(it) { draw(accent) } }
            GhostArt.face.getValue(shown).forEach { with(it) { draw(accent) } }
            val p = prop.value
            val worn = GhostArt.prop[shown]
            if (worn != null && p > 0.01f) {
                withTransform({
                    // Gafas y gorro caen desde arriba; lo demás crece en su sitio.
                    if (shown == GhostMood.GAFAS || shown == GhostMood.DUCHA) translate(top = -26f * (1f - p))
                    else scale(p, p, Offset(70f, 60f))
                }) { worn.forEach { with(it) { draw(accent) } } }
            }
        }
    }
}
