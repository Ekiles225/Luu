package com.aura.music.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Una versión publicada en GitHub más nueva que la instalada. */
data class AppUpdate(val version: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

/**
 * Actualizaciones sin Play Store: al abrir la app se mira la última versión publicada en GitHub;
 * si es más nueva, se ofrece descargarla y se abre el instalador de Android con ella.
 */
class Updater(private val context: Context, private val http: OkHttpClient) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** La versión nueva, o null si ya tienes la última (o no hay red). */
    suspend fun check(currentVersion: String): AppUpdate? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .build()
        val body = http.newCall(request).execute().use { if (it.isSuccessful) it.body.string() else null }
            ?: return@withContext null
        parseRelease(body)?.takeIf { isNewer(it.version, currentVersion) }
    }

    /** "Más tarde": no se vuelve a ofrecer esa versión hasta dentro de unos días. */
    fun postpone(version: String) {
        prefs.edit().putString(KEY_POSTPONED, version).putLong(KEY_POSTPONED_AT, System.currentTimeMillis()).apply()
    }

    fun isPostponed(version: String): Boolean =
        prefs.getString(KEY_POSTPONED, null) == version &&
            System.currentTimeMillis() - prefs.getLong(KEY_POSTPONED_AT, 0) < POSTPONE_MS

    /** Descarga la APK (avisando del progreso 0..1) y comprueba que la firma es la de Luu. */
    suspend fun download(update: AppUpdate, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // versiones viejas
        val file = File(dir, "Luu-${update.version}.apk")
        http.newCall(Request.Builder().url(update.apkUrl).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body
            val total = body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
            body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        if (!signedLikeThisApp(file)) {
            file.delete()
            throw SecurityException("La APK descargada no está firmada por Luu")
        }
        file
    }

    /** Abre el instalador de Android con la APK descargada. */
    fun install(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Solo se instala una APK firmada con la misma clave que la app que ya tienes. */
    @Suppress("DEPRECATION")
    private fun signedLikeThisApp(file: File): Boolean {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val archive = pm.getPackageArchiveInfo(file.path, flags)?.signingInfo ?: return false
            val installed = pm.getPackageInfo(context.packageName, flags).signingInfo ?: return false
            archive.apkContentsSigners.map { it.toCharsString() }.toSet() ==
                installed.apkContentsSigners.map { it.toCharsString() }.toSet()
        } else {
            val archive = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)?.signatures ?: return false
            val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures ?: return false
            archive.map { it.toCharsString() }.toSet() == installed.map { it.toCharsString() }.toSet()
        }
    }

    companion object {
        private const val LATEST_RELEASE_API = "https://api.github.com/repos/Ekiles225/Luu/releases/latest"
        private const val APK_NAME = "Luu.apk"
        private const val KEY_POSTPONED = "postponed_version"
        private const val KEY_POSTPONED_AT = "postponed_at"
        private const val POSTPONE_MS = 3L * 24 * 60 * 60 * 1000

        fun parseRelease(json: String): AppUpdate? = runCatching {
            val release = JSONObject(json)
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
            val assets = release.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name") == APK_NAME } ?: return null
            val url = apk.getString("browser_download_url")
            // Solo se descarga desde las releases de este repositorio.
            if (!url.startsWith("https://github.com/Ekiles225/Luu/releases/download/")) return null
            AppUpdate(
                version = release.getString("tag_name").removePrefix("v"),
                notes = release.optString("body"),
                apkUrl = url,
                sizeBytes = apk.optLong("size"),
            )
        }.getOrNull()

        /** Compara "1.2.10" con "1.2.9" número a número (ignora sufijos como "-test"). */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
