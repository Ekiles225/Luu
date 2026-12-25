# kotlinx.serialization (modelos de InnerTubeX)
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers class com.metrolist.innertubex.** { *; }
-keep class com.metrolist.innertubex.** { *; }
-dontwarn org.slf4j.**
-dontwarn io.ktor.**

# Métodos que llama el JavaScript de BotGuard (PoToken) desde el WebView: R8 no debe renombrarlos.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Luu es de código abierto: ofuscar no protege nada y volvería ilegibles los reportes de errores.
-dontobfuscate
-keepattributes SourceFile, LineNumberTable
