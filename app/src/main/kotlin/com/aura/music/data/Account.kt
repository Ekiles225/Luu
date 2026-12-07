package com.aura.music.data

import android.content.Context
import android.webkit.CookieManager

/** Lo que guarda Luu de tu sesión de YouTube Music. Nunca la contraseña: solo las cookies de sesión. */
data class AccountSession(
    val cookie: String,
    val visitorData: String?,
    val dataSyncId: String?,
)

data class AccountInfo(val name: String, val handle: String?, val photoUrl: String?)

/**
 * Guarda la sesión en preferencias privadas de la app (no salen del teléfono: la copia de
 * seguridad está desactivada en el manifiesto).
 */
class AccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    fun load(): AccountSession? {
        val cookie = prefs.getString(KEY_COOKIE, null) ?: return null
        return AccountSession(cookie, prefs.getString(KEY_VISITOR, null), prefs.getString(KEY_DATASYNC, null))
    }

    fun save(session: AccountSession) {
        prefs.edit()
            .putString(KEY_COOKIE, session.cookie)
            .putString(KEY_VISITOR, session.visitorData)
            .putString(KEY_DATASYNC, session.dataSyncId)
            .apply()
    }

    /** Cierra sesión: borra lo guardado y las cookies del WebView de inicio de sesión. */
    fun clear() {
        prefs.edit().clear().apply()
        CookieManager.getInstance().run {
            removeAllCookies(null)
            flush()
        }
    }

    private companion object {
        const val KEY_COOKIE = "cookie"
        const val KEY_VISITOR = "visitor_data"
        const val KEY_DATASYNC = "data_sync_id"
    }
}
