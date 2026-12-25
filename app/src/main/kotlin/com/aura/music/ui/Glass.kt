package com.aura.music.ui

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.Background
import com.aura.music.ui.theme.Surface

/**
 * Vidrio esmerilado hecho a mano: el contenido de la pantalla se graba en una capa ([layer]) y cada
 * superficie de vidrio vuelve a dibujar su trozo de esa capa con desenfoque (RenderEffect, Android
 * 12+), un velo de color y un borde brillante. Sin RenderEffect, solo el velo casi opaco.
 */
class GlassBackdrop(val layer: GraphicsLayer) {
    /** Posición del contenido grabado en la ventana, para saber qué trozo cae detrás del vidrio. */
    var origin by mutableStateOf(Offset.Zero)
}

val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** Graba el contenido (y lo dibuja normal) para que el vidrio pueda mostrarlo desenfocado. */
fun Modifier.glassBackdropSource(backdrop: GlassBackdrop): Modifier =
    onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }

private val SupportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Velo del vidrio: gris azulado, más claro que las tarjetas, para que no parezca un bloque negro. */
private val GlassTint = Color(0xFF2E2E3A)

/** Canto del cristal: más brillante arriba, casi invisible abajo. */
private val GlassRim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.05f)))

/** Posición del vidrio; se lee solo al dibujar, así moverse no recompone. */
private class GlassPosition { var value by mutableStateOf(Offset.Zero) }

/**
 * Superficie de vidrio. [veil] es cuánto la cubre el color de fondo: más alto donde hay texto
 * encima (mini reproductor) para que se lea sobre cualquier portada.
 */
@Composable
fun Modifier.liquidGlass(radius: Dp, veil: Float = 0.36f, blur: Dp = 24.dp): Modifier {
    val backdrop = LocalGlassBackdrop.current ?: return this
    val shape = remember(radius) { RoundedCornerShape(radius) }
    val blurLayer = rememberGraphicsLayer()
    val position = remember { GlassPosition() }
    val blurPx = with(LocalDensity.current) { blur.toPx() }
    return onGloballyPositioned { position.value = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            if (SupportsBlur) {
                blurLayer.renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
                val offset = backdrop.origin - position.value
                blurLayer.record {
                    translate(offset.x, offset.y) { drawLayer(backdrop.layer) }
                }
                // La copia no trae el fondo (está en un contenedor más arriba): sin esto el texto
                // nítido de debajo se vería a través del desenfoque.
                drawRect(Background)
                drawLayer(blurLayer)
                drawRect(GlassTint.copy(alpha = veil))
            } else {
                drawRect(Surface.copy(alpha = 0.92f))
            }
        }
        .border(1.dp, GlassRim, shape)
}

/** Altura de la barra flotante, sin contar la barra de gestos del sistema. */
val NavBarHeight = 56.dp
val MiniPlayerHeight = 80.dp

/**
 * Espacio que deben dejar abajo las listas para que su último elemento no quede tapado por la barra
 * flotante (y por el mini reproductor, si hay canción).
 */
@Composable
fun bottomContentPadding(hasSong: Boolean): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        NavBarHeight + 24.dp + if (hasSong) MiniPlayerHeight else 0.dp
