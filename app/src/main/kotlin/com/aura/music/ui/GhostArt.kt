package com.aura.music.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser

/** Un trazo del dibujo, en un lienzo de 100×100. [color] nulo = color de la canción. */
class GhostStroke(data: String, private val color: Long?, private val width: Float) {
    private val path: Path = PathParser().parsePathString(data).toPath()

    fun DrawScope.draw(accent: Color) {
        val c = if (color == null) accent else Color(color)
        if (width == 0f) drawPath(path, c)
        else drawPath(path, c, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun fill(data: String, color: Long?) = GhostStroke(data, color, 0f)
private fun line(data: String, color: Long?, width: Float) = GhostStroke(data, color, width)

/** Gesto del fantasmita: su cara y, si toca, algo que se pone o sostiene. El nombre se usa en strings.xml. */
enum class GhostMood { NORMAL, BAILAR, FELIZ, GAFAS, CAFE, DORMIR, CANTAR, DUCHA, SUSTO, PENSAR, SECRETO }

/** Dibujos del fantasmita del logo. Se preparan una sola vez, la primera vez que aparece. */
object GhostArt {
    val body = listOf(
        // @body
        fill("M50 13 C68 13 78 27 78 46 C78 62 80 74 85 84 C79 90 73 85 68 84 C62 83 59 91 52 91 C45 91 43 84 36 85 C29 86 25 93 15 88 C23 78 23 62 23 46 C23 27 32 13 50 13 Z", 0xFFF6F5FC),
        fill("M23 50 C23 66 22 78 15 88 C22 91 27 88 31 86 C32 72 29 58 23 50 Z", 0xFFD8D3EE),
        line("M25 40 C25 20 36 9 50.5 9 C65 9 76 20 76 40", 0xFF2B2A3A, 6.5f),
        line("M28 27 C32 16 40 9.5 50.5 9.5 C61 9.5 69 16 73 27", null, 3f),
        fill("M23 34 C16 34 13 39 13 45 C13 51 16 56 23 56 C27 56 28 54 28 51 L28 39 C28 36 27 34 23 34 Z", 0xFF2B2A3A),
        fill("M21 37 C17 37 16 41 16 45 C16 49 17 53 21 53 C23 53 24 52 24 50 L24 40 C24 38 23 37 21 37 Z", null),
        fill("M78 34 C85 34 88 39 88 45 C88 51 85 56 78 56 C75 56 74 54 74 51 L74 39 C74 36 75 34 78 34 Z", 0xFF2B2A3A),
        fill("M80 37 C84 37 85 41 85 45 C85 49 84 53 80 53 C78 53 77.5 52 77.5 50 L77.5 40 C77.5 38 78 37 80 37 Z", null),
        fill("M36 53 A4 2.6 0 1 0 44 53 A4 2.6 0 1 0 36 53 Z", 0xFFFFC2D2),
        fill("M62 53 A4 2.6 0 1 0 70 53 A4 2.6 0 1 0 62 53 Z", 0xFFFFC2D2),
        // @end
    )

    private val arms = listOf(
        // @arms
        fill("M27 64 C19 62 13 66 15 71 C17 76 25 74 29 70 Z", 0xFFE9E6F6),
        fill("M76 64 C84 61 90 65 88 70 C86 75 79 74 74 70 Z", 0xFFE9E6F6),
        // @end
    )
    private val armsUp = listOf(
        // @armsUp
        fill("M27 70 C17 69 10 62 13 58 C16 55 24 60 30 64 Z", 0xFFE9E6F6),
        fill("M75 70 C85 69 92 62 89 58 C86 55 78 60 72 64 Z", 0xFFE9E6F6),
        // @end
    )
    private val eyes = listOf(
        // @eyes
        fill("M41.5 43 A3.5 5 0 1 0 48.5 43 A3.5 5 0 1 0 41.5 43 Z", 0xFF1B1A26),
        fill("M57.5 43 A3.5 5 0 1 0 64.5 43 A3.5 5 0 1 0 57.5 43 Z", 0xFF1B1A26),
        fill("M44.6 41 A1.3 1.3 0 1 0 47.2 41 A1.3 1.3 0 1 0 44.6 41 Z", 0xFFFFFFFF),
        fill("M60.6 41 A1.3 1.3 0 1 0 63.2 41 A1.3 1.3 0 1 0 60.6 41 Z", 0xFFFFFFFF),
        // @end
    )
    private val smile = listOf(
        // @smile
        line("M48 53 Q53 58.5 58 53", 0xFF1B1A26, 2.4f),
        // @end
    )
    private val happy = listOf(
        // @happy
        line("M41 45 Q45 38 49 45", 0xFF1B1A26, 2.8f),
        line("M57 45 Q61 38 65 45", 0xFF1B1A26, 2.8f),
        fill("M47 52 L59 52 C59 61 47 61 47 52 Z", 0xFF1B1A26),
        fill("M50 57.5 C51.5 55.8 54.5 55.8 56 57.5 C54.5 59 51.5 59 50 57.5 Z", 0xFFFF6F91),
        // @end
    )
    private val asleep = listOf(
        // @asleep
        line("M41 43 Q45 48 49 43", 0xFF1B1A26, 2.6f),
        line("M57 43 Q61 48 65 43", 0xFF1B1A26, 2.6f),
        fill("M50.8 55 A2.4 2.8 0 1 0 55.6 55 A2.4 2.8 0 1 0 50.8 55 Z", 0xFF1B1A26),
        // @end
    )
    private val scared = listOf(
        // @scared
        fill("M39 42 A6 7 0 1 0 51 42 A6 7 0 1 0 39 42 Z", 0xFF1B1A26),
        fill("M55 42 A6 7 0 1 0 67 42 A6 7 0 1 0 55 42 Z", 0xFF1B1A26),
        fill("M45 39 A2.3 2.3 0 1 0 49.6 39 A2.3 2.3 0 1 0 45 39 Z", 0xFFFFFFFF),
        fill("M61 39 A2.3 2.3 0 1 0 65.6 39 A2.3 2.3 0 1 0 61 39 Z", 0xFFFFFFFF),
        fill("M48 58 A5 6 0 1 0 58 58 A5 6 0 1 0 48 58 Z", 0xFF1B1A26),
        // @end
    )
    private val lookingUp = listOf(
        // @lookingUp
        fill("M40.5 42 A4.5 5.5 0 1 0 49.5 42 A4.5 5.5 0 1 0 40.5 42 Z", 0xFF1B1A26),
        fill("M56.5 42 A4.5 5.5 0 1 0 65.5 42 A4.5 5.5 0 1 0 56.5 42 Z", 0xFF1B1A26),
        fill("M45 38.8 A1.9 1.9 0 1 0 48.8 38.8 A1.9 1.9 0 1 0 45 38.8 Z", 0xFFFFFFFF),
        fill("M61 38.8 A1.9 1.9 0 1 0 64.8 38.8 A1.9 1.9 0 1 0 61 38.8 Z", 0xFFFFFFFF),
        line("M50 55 Q54 53 57 55", 0xFF1B1A26, 2.4f),
        // @end
    )
    private val wink = listOf(
        // @wink
        fill("M41.5 43 A3.5 5 0 1 0 48.5 43 A3.5 5 0 1 0 41.5 43 Z", 0xFF1B1A26),
        fill("M44.6 41 A1.3 1.3 0 1 0 47.2 41 A1.3 1.3 0 1 0 44.6 41 Z", 0xFFFFFFFF),
        line("M57 44 Q61 39.5 65 44", 0xFF1B1A26, 2.8f),
        // @end
    )

    private val shades = listOf(
        // @shades
        line("M29 38 L76 38", 0xFF14131C, 2.6f),
        fill("M34 36.5 L51 36.5 C52 46 49 50.5 43 50.5 C36.5 50.5 33.5 46 34 36.5 Z", 0xFF14131C),
        fill("M55 36.5 L72 36.5 C72.5 46 69.5 50.5 63 50.5 C57 50.5 54 46 55 36.5 Z", 0xFF14131C),
        line("M39 46 L45 39.5", 0xFF8D89A8, 2f),
        line("M60 46 L66 39.5", 0xFF8D89A8, 2f),
        // @end
    )
    private val smirk = listOf(
        // @smirk
        line("M48 56 Q55 59 60 53.5", 0xFF1B1A26, 2.4f),
        // @end
    )
    private val coffee = listOf(
        // @coffee
        line("M92 69 C99 68 99 78 91 78", null, 3f),
        fill("M74 64 L93 64 L91 80 C91 82.5 89.5 84 87 84 L80 84 C77.5 84 76 82.5 76 80 Z", null),
        fill("M74 64 A9.5 2.6 0 1 0 93 64 A9.5 2.6 0 1 0 74 64 Z", 0xFF5B3A29),
        line("M80 57 C77 53 83 51 80 46", 0xFFCFCBE0, 2.2f),
        line("M87 57 C84 53 90 51 87 46", 0xFFCFCBE0, 2.2f),
        fill("M70 70 C75 66 81 68 80 73 C79 77 73 77 69 75 Z", 0xFFE9E6F6),
        // @end
    )
    private val zzz = listOf(
        // @zzz
        line("M80 22 L88 22 L80 31 L88 31", 0xFFFFFFFF, 2.8f),
        line("M91 6 L98 6 L91 14 L98 14", 0xFFFFFFFF, 2.3f),
        // @end
    )
    private val mic = listOf(
        // @mic
        line("M66 65 L77 80", 0xFF3A394C, 5f),
        fill("M56.5 60 A6.5 6.5 0 1 0 69.5 60 A6.5 6.5 0 1 0 56.5 60 Z", 0xFF9C99B3),
        line("M59 57 L67 63", 0xFFD8D6E6, 1.4f),
        line("M61 54.8 L68.8 60.5", 0xFFD8D6E6, 1.4f),
        fill("M78 66 C71 65 67 70 70 74 C73 78 79 76 81 72 Z", 0xFFE9E6F6),
        line("M93 15 L93 28", null, 2.4f),
        fill("M86 28 A3.6 3 0 1 0 93.2 28 A3.6 3 0 1 0 86 28 Z", null),
        line("M93 15 Q97 17 98 21", null, 2.4f),
        // @end
    )
    private val shower = listOf(
        // @shower
        fill("M26 27 C27 9 38 2 50 2 C63 2 74 9 75 27 C67 31 34 31 26 27 Z", 0xFF7CC8F5),
        line("M26 27 C34 31 67 31 75 27", 0xFFE4F5FF, 4f),
        fill("M37 14 A3 3 0 1 0 43 14 A3 3 0 1 0 37 14 Z", 0xFFE4F5FF),
        fill("M52 9 A3 3 0 1 0 58 9 A3 3 0 1 0 52 9 Z", 0xFFE4F5FF),
        fill("M61 19 A3 3 0 1 0 67 19 A3 3 0 1 0 61 19 Z", 0xFFE4F5FF),
        fill("M92 18 C96 24 96 29 92 29 C88 29 88 24 92 18 Z", 0xFF7CC8F5),
        fill("M8 18 C12 24 12 29 8 29 C4 29 4 24 8 18 Z", 0xFF7CC8F5),
        fill("M95 62 C98 67 98 71 95 71 C92 71 92 67 95 62 Z", 0xFF7CC8F5),
        // @end
    )
    private val question = listOf(
        // @question
        line("M84 14 C84 5 97 6 96 14 C95.5 19 90 18.5 90 24", null, 3.6f),
        fill("M87.7 31 A2.3 2.3 0 1 0 92.3 31 A2.3 2.3 0 1 0 87.7 31 Z", null),
        // @end
    )
    private val zipper = listOf(
        // @zipper
        // Boca cerrada con cremallera.
        line("M43 56 L63 56", 0xFF1B1A26, 2.6f),
        line("M47 53.4 L47 58.6", 0xFF1B1A26, 1.8f),
        line("M51 53.4 L51 58.6", 0xFF1B1A26, 1.8f),
        line("M55 53.4 L55 58.6", 0xFF1B1A26, 1.8f),
        line("M59 53.4 L59 58.6", 0xFF1B1A26, 1.8f),
        line("M64.5 56.5 L66 63", null, 3.6f),
        // @end
    )

    /** Cara (debajo) según el gesto. */
    val face: Map<GhostMood, List<GhostStroke>> = GhostMood.entries.associateWith {
        when (it) {
            GhostMood.NORMAL -> arms + eyes + smile
            GhostMood.BAILAR -> armsUp + happy
            GhostMood.FELIZ -> armsUp + happy
            GhostMood.GAFAS -> arms + eyes + smirk
            GhostMood.CAFE -> arms.take(1) + eyes + smile
            GhostMood.DORMIR -> arms + asleep
            GhostMood.CANTAR -> arms.take(1) + happy
            GhostMood.DUCHA -> armsUp + happy
            GhostMood.SUSTO -> armsUp + scared
            GhostMood.PENSAR -> arms + lookingUp
            GhostMood.SECRETO -> arms + wink
        }
    }

    /** Lo que se pone o sostiene; entra con su propia animación. */
    val prop: Map<GhostMood, List<GhostStroke>> = mapOf(
        GhostMood.GAFAS to shades,
        GhostMood.CAFE to coffee,
        GhostMood.DORMIR to zzz,
        GhostMood.CANTAR to mic,
        GhostMood.DUCHA to shower,
        GhostMood.PENSAR to question,
        GhostMood.SECRETO to zipper,
    )
}
