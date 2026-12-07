# Luu

Cliente de YouTube Music para Android: Kotlin, Jetpack Compose, Media3 e [InnerTubeX](https://github.com/MetrolistGroup/innertubex).

## Abrir y ejecutar
1. Abre esta carpeta en Android Studio (versión reciente con soporte para AGP 9.5).
2. Deja que sincronice Gradle (descarga InnerTubeX desde JitPack).
3. Ejecuta en un dispositivo o emulador con Android 8.0+.

## Estructura
- `data/YouTubeMusic.kt`: único punto de contacto con YouTube (búsqueda, radio, URL de audio con caché).
- `player/PlaybackService.kt`: ExoPlayer + MediaSession. Caché en disco → `AuraDataSource` → red.
- `player/AuraDataSource.kt`: según lo que devuelva YouTube, lee de una URL directa o de una sesión SABR.
- `player/SabrSession.kt`: arma el archivo de audio a partir de los trozos SABR y permite adelantar.
- `potoken/`: genera PoTokens ejecutando BotGuard en un WebView invisible (adaptado de Metrolist). Solo se usa si YouTube los pide.
- `player/PlayerConnection.kt`: la UI controla el servicio mediante un MediaController.
- `data/Recommender.kt`: mix "Para ti" propio (afinidad por escuchas, favoritos y saltos; mezcla de varias radios; variedad de artistas).
- `data/Account.kt` + `ui/LoginScreen.kt`: inicio de sesión de YouTube Music con la página oficial de Google (solo se guardan las cookies de sesión).
- `ui/`: Compose. El color de acento se extrae de la portada que suena.

## Pruebas
- `./gradlew :app:testDebugUnitTest`: pruebas contra YouTube real (necesitan red). `SabrSessionTest` comprueba que el audio armado por SABR es idéntico byte a byte a la descarga directa.
- `./gradlew assembleDebug -PforceSabr`: compila una versión que pide SABR siempre, para probarlo en el teléfono.
- `./gradlew assembleDebug -PforceClient=WEB_REMIX`: fuerza un cliente que exige PoToken (en logcat: `AuraTokenProvider: PoToken ok`).

## Limitaciones conocidas (siguientes pasos)
- BotGuard cambia a menudo: si el PoToken deja de generarse, revisar los cambios de `BotGuardPoTokenMinter.kt` y `po_token.html` en Metrolist.

## Licencia y aviso
Luu se distribuye bajo la licencia GPL-3.0 (ver `LICENSE`), igual que InnerTubeX, de la que depende.
Usar YouTube Music de esta forma va contra sus Términos de Servicio.
