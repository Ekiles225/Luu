package com.aura.music.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aura.music.R
import com.aura.music.data.AccountSession
import org.json.JSONArray

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"

/**
 * Inicio de sesión con la página oficial de Google, dentro de la app. Tú escribes tus datos en
 * Google; Luu no ve ni guarda la contraseña. Cuando Google te devuelve a music.youtube.com,
 * Luu copia las cookies de sesión (como haría el navegador) y cierra esta pantalla.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onDone: (AccountSession) -> Unit, onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var finished by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onClose()
    }

    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { detectTapGestures { } } // que los toques no lleguen a la app de debajo
            .statusBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.titleMedium)
        }
        Box(Modifier.fillMaxWidth()) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true // la página de Google lo necesita
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                            loading = true
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            loading = false
                            if (finished || url == null || Uri.parse(url).host != "music.youtube.com") return
                            val cookie = CookieManager.getInstance().getCookie(url) ?: return
                            if ("SAPISID" !in cookie) return // aún no hay sesión (p. ej. visitante sin cuenta)
                            finished = true
                            // Datos de la sesión que YouTube Music deja en su propia página.
                            view.evaluateJavascript(
                                "(function(){var c=(window.yt&&yt.config_)||{};" +
                                    "return [c.VISITOR_DATA||null,c.DATASYNC_ID||null];})()",
                            ) { raw ->
                                val values = runCatching { JSONArray(raw) }.getOrNull()
                                fun at(i: Int) = values?.optString(i)?.takeIf { it.isNotEmpty() && it != "null" }
                                CookieManager.getInstance().flush()
                                onDone(AccountSession(cookie, at(0), at(1)?.substringBefore("||")))
                            }
                        }
                    }
                    loadUrl(LOGIN_URL)
                    webView = this
                }
            },
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.run {
                stopLoading()
                destroy()
            }
            webView = null
        }
    }
}
