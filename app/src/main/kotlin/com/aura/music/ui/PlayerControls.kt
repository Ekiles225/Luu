package com.aura.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.aura.music.player.PlayerUiState
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TwoPi = (2 * PI).toFloat()

/** Fase que avanza en bucle solo mientras [running]; en pausa se queda quieta (sin gastar batería). */
@Composable
private fun rememberLoopingPhase(running: Boolean, periodMs: Int): Float {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(running) {
        while (running) {
            phase.snapTo(phase.value % TwoPi)
            phase.animateTo(phase.value + TwoPi, tween(periodMs, easing = LinearEasing))
        }
    }
    return phase.value
}

/**
 * Línea de tiempo "gusanito": la parte ya escuchada ondula mientras suena y se alisa al pausar.
 * Se toca o se arrastra para saltar; el tirador crece mientras lo sostienes.
 */
@Composable
fun WavySeekBar(
    fraction: Float,
    playing: Boolean,
    onSeeking: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    color: Color = Color.White,
) {
    var dragging by remember { mutableStateOf(false) }
    val amplitude by animateFloatAsState(if (playing && !dragging) 1f else 0f, tween(450), label = "amp")
    val thumb by animateFloatAsState(if (dragging) 1.35f else 1f, spring(dampingRatio = 0.5f), label = "thumb")
    val phase = rememberLoopingPhase(playing, 1400)
    val seeking by rememberUpdatedState(onSeeking)
    val finished by rememberUpdatedState(onSeekFinished)

    Canvas(
        Modifier.fillMaxWidth().height(36.dp).pointerInput(Unit) {
            val pad = 10.dp.toPx()
            fun at(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                dragging = true
                seeking(at(down.position.x))
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    seeking(at(change.position.x))
                    change.consume()
                }
                dragging = false
                finished()
            }
        },
    ) {
        val pad = 10.dp.toPx()
        val cy = size.height / 2
        val start = pad
        val end = size.width - pad
        val x = start + (end - start) * fraction.coerceIn(0f, 1f)
        val stroke = 4.dp.toPx()
        val waveLength = 30.dp.toPx()
        val amp = 3.5.dp.toPx() * amplitude

        // Resto de la canción: línea recta tenue.
        if (end > x) drawLine(color.copy(alpha = 0.22f), Offset(x, cy), Offset(end, cy), stroke, StrokeCap.Round)
        // Lo ya escuchado: onda que se suaviza al acercarse al tirador para empalmar sin saltos.
        if (x > start) {
            val path = Path()
            var px = start
            val step = 2.dp.toPx()
            val fade = waveLength / 2
            while (true) {
                val taper = ((x - px) / fade).coerceIn(0f, 1f)
                val py = cy + amp * taper * sin(TwoPi * (px - start) / waveLength - phase)
                if (px == start) path.moveTo(px, py) else path.lineTo(px, py)
                if (px >= x) break
                px = (px + step).coerceAtMost(x)
            }
            drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        // Tirador: pastilla vertical.
        val tw = 5.dp.toPx() * thumb
        val th = 20.dp.toPx() * thumb
        drawRoundRect(color, Offset(x - tw / 2, cy - th / 2), Size(tw, th), CornerRadius(tw / 2))
    }
}

/**
 * Botón de reproducir/pausar con forma del fantasmita de Luu: cabeza redonda, audífonos y la cola
 * ondulada. Mientras suena flota y mueve la cola; en pausa se queda quieto.
 */
@Composable
fun GhostPlayButton(state: PlayerUiState, accent: Color, onClick: () -> Unit, size: Dp = 88.dp) {
    val playing = state.isPlaying
    val phase = rememberLoopingPhase(playing, 1800)
    val float by animateFloatAsState(if (playing) 1f else 0f, tween(500), label = "float")
    val bob = sin(phase) * float

    Box(
        Modifier.size(size)
            .graphicsLayer { translationY = bob * 3.dp.toPx() }
            .pressClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) { drawGhost(accent, phase, float) }
        val mode = when {
            state.isBuffering -> 0
            playing -> 1
            else -> 2
        }
        AnimatedContent(
            mode,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(initialScale = 0.5f, animationSpec = spring(dampingRatio = 0.5f, stiffness = 500f))) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.5f))
            },
            // La cara del fantasma (el icono) va un poco por encima del centro.
            modifier = Modifier.offset { IntOffset(0, -(size * 0.04f).toPx().roundToInt()) },
            label = "ghostIcon",
        ) { m ->
            if (m == 0) {
                CircularProgressIndicator(Modifier.size(size * 0.36f), strokeWidth = 3.dp, color = Color.Black)
            } else {
                Icon(
                    if (m == 1) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(size * 0.46f),
                )
            }
        }
    }
}

private fun DrawScope.drawGhost(accent: Color, phase: Float, motion: Float) {
    val w = size.width
    val h = size.height
    val bodyW = w * 0.78f
    val left = (w - bodyW) / 2
    val right = left + bodyW
    val r = bodyW / 2
    val top = h * 0.04f
    val headCy = top + r
    val hem = h * 0.84f
    val bump = h * 0.07f

    // Halo suave del color de la canción mientras suena.
    if (motion > 0f) {
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = 0.35f * motion), Color.Transparent), center = Offset(w / 2, h / 2), radius = w * 0.75f),
            radius = w * 0.75f,
        )
    }

    val body = Path().apply {
        moveTo(left, headCy)
        arcTo(androidx.compose.ui.geometry.Rect(left, top, right, top + 2 * r), 180f, 180f, false)
        lineTo(right, hem)
        // Cola de tres ondas; cada una sube y baja desfasada mientras suena.
        val n = 3
        val seg = bodyW / n
        for (i in 0 until n) {
            val x0 = right - i * seg
            val x1 = x0 - seg
            val wobble = 1f + 0.35f * motion * sin(phase + i * TwoPi / n)
            quadraticTo((x0 + x1) / 2, hem + bump * 2 * wobble, x1, hem)
        }
        close()
    }
    drawPath(body, Color.White)

    // Audífonos: banda sobre la cabeza y almohadillas a los lados.
    val cupW = w * 0.11f
    val cupH = w * 0.24f
    val cupY = headCy - cupH * 0.35f
    drawArc(
        accent, startAngle = 200f, sweepAngle = 140f, useCenter = false,
        topLeft = Offset(left - cupW * 0.15f, top - h * 0.03f), size = Size(bodyW + cupW * 0.3f, 2 * r),
        style = Stroke(w * 0.035f, cap = StrokeCap.Round),
    )
    drawRoundRect(accent, Offset(left - cupW * 0.55f, cupY), Size(cupW, cupH), CornerRadius(cupW / 2))
    drawRoundRect(accent, Offset(right - cupW * 0.45f, cupY), Size(cupW, cupH), CornerRadius(cupW / 2))
}

/**
 * Siguiente/anterior con dos triángulos redondeados. Al tocar, los triángulos "avanzan": el de
 * delante se encoge y sale, el de atrás pasa al frente y nace uno nuevo detrás.
 */
@Composable
fun SkipButton(forward: Boolean, enabled: Boolean, onClick: () -> Unit, size: Dp = 64.dp) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val color = if (enabled) Color.White else Color.White.copy(alpha = 0.3f)
    Box(
        Modifier.size(size).clip(CircleShape).clickable(
            enabled = enabled,
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(bounded = true),
        ) {
            scope.launch {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
                progress.snapTo(0f)
            }
            onClick()
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.5f).graphicsLayer { scaleX = if (forward) 1f else -1f }) {
            val p = progress.value
            val triW = this.size.width / 2
            val triH = this.size.height * 0.7f
            val cy = this.size.height / 2
            // Tres "puestos": -1 entra por detrás, 0 es el de atrás, 1 el de delante, 2 ya salió.
            for (slot in listOf(-1f + p, p, 1f + p)) {
                val s = when {
                    slot < 0f -> 1f + slot
                    slot > 1f -> 2f - slot
                    else -> 1f
                }.coerceIn(0f, 1f)
                if (s <= 0.01f) continue
                val x = slot.coerceIn(0f, 1f) * triW
                translate(left = x) { drawRoundedTriangle(triW, triH, cy, s, color) }
            }
        }
    }
}

private fun DrawScope.drawRoundedTriangle(w: Float, h: Float, cy: Float, scale: Float, color: Color) {
    val sw = w * scale
    val sh = h * scale
    val ox = (w - sw) / 2
    val inset = 2.dp.toPx()
    val path = Path().apply {
        moveTo(ox + inset, cy - sh / 2 + inset)
        lineTo(ox + sw - inset, cy)
        lineTo(ox + inset, cy + sh / 2 - inset)
        close()
    }
    drawPath(path, color)
    // Trazo grueso con uniones redondas = esquinas suaves.
    drawPath(path, color, style = Stroke(inset * 2, join = StrokeJoin.Round))
}

/**
 * Corazón de favoritos: al marcarlo da un salto, suelta un anillo y una lluvia de puntitos del
 * color de la canción, con una vibración suave.
 */
@Composable
fun FavoriteButton(isFavorite: Boolean, accent: Color, contentDescription: String, onToggle: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pop = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) }
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val p = burst.value
            if (p >= 1f) return@Canvas
            val c = center
            val e = 1f - (1f - p) * (1f - p) // sale rápido y frena
            // Anillo que se expande y se adelgaza.
            drawCircle(
                accent.copy(alpha = (1f - p) * 0.9f),
                radius = 8.dp.toPx() + 18.dp.toPx() * e,
                center = c,
                style = Stroke(5.dp.toPx() * (1f - p)),
            )
            // Puntitos en dos coronas, alternando color.
            for (i in 0 until 10) {
                val a = i * TwoPi / 10 + if (i % 2 == 0) 0f else 0.25f
                val dist = 14.dp.toPx() + (if (i % 2 == 0) 20.dp else 15.dp).toPx() * e
                val dot = (if (i % 2 == 0) 3.2.dp else 2.4.dp).toPx() * (1f - p)
                drawCircle(
                    if (i % 2 == 0) accent else Color.White,
                    radius = dot,
                    center = Offset(c.x + cos(a) * dist, c.y + sin(a) * dist),
                    alpha = (1f - p).coerceIn(0f, 1f),
                )
            }
        }
        IconButton(onClick = {
            if (!isFavorite) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                scope.launch { burst.snapTo(0f); burst.animateTo(1f, tween(650)) }
                scope.launch { pop.snapTo(0.55f); pop.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 420f)) }
            } else {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch { pop.snapTo(0.8f); pop.animateTo(1f, spring(dampingRatio = 0.6f)) }
            }
            onToggle()
        }) {
            Icon(
                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription,
                tint = if (isFavorite) accent else Color.White,
                modifier = Modifier.size(28.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value },
            )
        }
    }
}
