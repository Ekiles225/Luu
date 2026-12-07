package com.aura.music.potoken

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Genera los PoTokens que YouTube exige a algunos clientes, ejecutando BotGuard (el código
 * anti-bots de Google) en un WebView invisible. Basado en AndroidTokenProvider de Metrolist,
 * simplificado: un solo minter en este proceso, sin servicio aparte.
 *
 * Por cada canción hacen falta dos tokens:
 *  - playerRequestToken: ligado a la sesión (visitorData); se genera una vez por minter.
 *  - streamingDataToken: ligado a la canción (videoId).
 */
class AuraTokenProvider(context: Context) : TokenProvider {
    private val appContext = context.applicationContext

    override val capabilities = TokenProviderCapabilities(
        providers = setOf(PoTokenProviderKind.WEB_BOTGUARD, PoTokenProviderKind.WEBPAGE_ATTESTATION),
        usesWebView = true,
    )

    private val mutex = Mutex()
    private var minter: BotGuardPoTokenMinter? = null
    private var minterVisitorData: String? = null
    private var minterCookie: String? = null
    private var sessionToken: String? = null
    private val cache = HashMap<String, Pair<PoTokenResult, Long>>() // videoId -> (tokens, caduca)
    private var failedUntil = 0L

    override suspend fun getPoToken(videoId: String, visitorData: String, cookie: String?): PoTokenResult? =
        withContext(Dispatchers.Main.immediate) {
            mutex.withLock { mint(videoId, visitorData, cookie) }
        }

    private suspend fun mint(videoId: String, visitorData: String, cookie: String?): PoTokenResult? {
        val now = System.currentTimeMillis()
        cache.entries.removeAll { now >= it.value.second }
        cache[videoId]?.let { (result, _) ->
            if (result.visitorData == visitorData) return result
        }
        // Tras un fallo esperamos un poco: reintentar en bucle no ayuda y gasta batería y datos.
        if (SystemClock.elapsedRealtime() < failedUntil) return null

        val started = SystemClock.elapsedRealtime()
        return try {
            val active = currentMinter(videoId, visitorData, cookie)
            val session = sessionToken ?: active.generate(visitorData).also { sessionToken = it }
            val result = PoTokenResult(
                playerRequestToken = session,
                streamingDataToken = active.generate(videoId),
                visitorData = visitorData,
            )
            cache[videoId] = result to minOf(now + TOKEN_TTL_MS, active.expiresAtMs)
            Log.i(TAG, "PoToken ok in ${SystemClock.elapsedRealtime() - started} ms")
            result
        } catch (e: CancellationException) {
            reset()
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "PoToken failed after ${SystemClock.elapsedRealtime() - started} ms: ${e::class.simpleName}")
            reset()
            failedUntil = SystemClock.elapsedRealtime() + FAILURE_COOLDOWN_MS
            null
        }
    }

    /** Reutiliza el minter si sigue vivo y es de la misma sesión; si no, crea uno nuevo. */
    private suspend fun currentMinter(videoId: String, visitorData: String, cookie: String?): BotGuardPoTokenMinter {
        minter?.let {
            if (!it.isDead && !it.isExpired && minterVisitorData == visitorData && minterCookie == cookie) return it
        }
        reset()
        return BotGuardPoTokenMinter.create(appContext, visitorData, cookie, videoId).also {
            minter = it
            minterVisitorData = visitorData
            minterCookie = cookie
        }
    }

    private fun reset() {
        minter?.close()
        minter = null
        minterVisitorData = null
        minterCookie = null
        sessionToken = null
        cache.clear()
    }

    override suspend fun invalidateAttestation() = close()

    override suspend fun close() {
        withContext(NonCancellable + Dispatchers.Main.immediate) {
            mutex.withLock { reset() }
        }
    }

    private companion object {
        const val TAG = "AuraTokenProvider"
        const val TOKEN_TTL_MS = 10L * 60 * 1000
        const val FAILURE_COOLDOWN_MS = 30_000L
    }
}
