package com.aura.music.data

import android.content.Context
import android.os.Build
import com.aura.music.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Anota en el teléfono lo último que falló, para poder contarlo si el usuario decide reportarlo.
 * Nada se envía solo: el texto se enseña entero antes de compartirlo.
 */
object ProblemLog {
    private const val MAX_EVENTS = 25
    private const val MAX_TRACE = 3_500
    private val URL = Regex("""(https?://[^/\s?]+)\S*""")
    private val EMAIL = Regex("""[\w.+-]+@[\w-]+\.[\w.]+""")

    private val IP = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")

    private val events = ArrayDeque<String>()
    private lateinit var crashFile: File

    fun install(context: Context) {
        crashFile = File(context.filesDir, "last_crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                crashFile.writeText(
                    buildString {
                        appendLine("Cierre inesperado: ${stamp()} · Luu ${BuildConfig.VERSION_NAME}")
                        appendLine(clean(error.stackTraceToString()).take(MAX_TRACE))
                        append(recentEvents())
                    },
                )
            }
            previous?.uncaughtException(thread, error) // Android sigue cerrando la app como siempre
        }
    }

    @Synchronized
    fun add(event: String) {
        events.addLast("${stamp()} ${clean(event)}")
        while (events.size > MAX_EVENTS) events.removeFirst()
    }

    @Synchronized
    private fun recentEvents() = events.joinToString("\n")

    fun hasCrash(): Boolean = crashFile.exists()
    fun clearCrash() { crashFile.delete() }

    /** Lo que se compartirá, además de lo que escriba el usuario. */
    fun report(): String = buildString {
        appendLine("Luu ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
        val recent = recentEvents()
        if (recent.isNotBlank()) { appendLine(); appendLine("Últimos eventos:"); appendLine(recent) }
        runCatching { crashFile.takeIf { it.exists() }?.readText() }.getOrNull()?.let { appendLine(); append(it) }
    }.trim()

    /** Fuera direcciones completas (llevan claves temporales), correos e IP. */
    internal fun clean(text: String): String = text.replace(URL, "$1/…").replace(EMAIL, "(correo)").replace(IP, "(ip)")

    private fun stamp() = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(Date())
}
