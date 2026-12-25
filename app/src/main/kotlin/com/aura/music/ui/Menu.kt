package com.aura.music.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private val MenuShape = RoundedCornerShape(22.dp)
private val MenuFill = Brush.verticalGradient(listOf(Color(0xFF2A2A34), Color(0xFF1E1E26)))
private val MenuRim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.04f)))

/** Coloca el menú bajo el botón (o encima si no cabe) y recuerda desde dónde debe "brotar". */
private class MenuPosition(private val margin: Int) : PopupPositionProvider {
    var origin by mutableStateOf(TransformOrigin(1f, 0f))

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val w = popupContentSize.width
        val h = popupContentSize.height
        val x = (anchorBounds.right - w).coerceIn(margin, (windowSize.width - w - margin).coerceAtLeast(margin))
        val fitsBelow = anchorBounds.bottom + h <= windowSize.height - margin
        val y = if (fitsBelow) anchorBounds.bottom else (anchorBounds.top - h).coerceAtLeast(margin)
        origin = TransformOrigin(
            pivotFractionX = if (w > 0) ((anchorBounds.center.x - x).toFloat() / w).coerceIn(0f, 1f) else 1f,
            pivotFractionY = if (fitsBelow) 0f else 1f,
        )
        return IntOffset(x, y)
    }
}

/**
 * Menú de opciones de Luu: tarjeta redondeada que brota desde el botón con un pequeño rebote
 * (estilo Apple Music) y se encoge de vuelta al cerrarse.
 */
@Composable
fun LuuMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = expanded
    if (!state.currentState && !state.targetState) return

    val margin = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(margin) { MenuPosition(margin) }
    Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true)) {
        val transition = rememberTransition(state, label = "menu")
        val scale by transition.animateFloat(
            transitionSpec = { if (targetState) spring(dampingRatio = 0.62f, stiffness = 520f) else tween(150) },
            label = "scale",
        ) { if (it) 1f else 0.5f }
        val alpha by transition.animateFloat(
            transitionSpec = { tween(if (targetState) 140 else 120) },
            label = "alpha",
        ) { if (it) 1f else 0f }

        // El margen deja sitio para la sombra.
        Box(Modifier.padding(4.dp)) {
            Column(
                Modifier
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale; this.alpha = alpha
                        transformOrigin = position.origin
                    }
                    .shadow(18.dp, MenuShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(MenuShape)
                    .background(MenuFill)
                    .border(1.dp, MenuRim, MenuShape)
                    .width(IntrinsicSize.Max)
                    .widthIn(min = 220.dp, max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    ProvideTextStyle(MaterialTheme.typography.bodyLarge) { content() }
                }
            }
        }
    }
}

/** Opción del menú: icono, texto y, si hace falta, algo al final (un interruptor, por ejemplo). */
@Composable
fun LuuMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leadingIcon() }
            Spacer(Modifier.width(14.dp))
        }
        Box(Modifier.weight(1f)) { text() }
        if (trailingIcon != null) {
            Spacer(Modifier.width(12.dp))
            trailingIcon()
        }
    }
}
