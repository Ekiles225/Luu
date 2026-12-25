import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.aura.music"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.aura.music"
        minSdk = 26
        targetSdk = 37
        versionCode = (project.findProperty("versionCodeOverride") as String?)?.toInt() ?: 10
        // -PversionNameOverride=0.1.0-test: para probar el aviso de actualización contra GitHub.
        versionName = (project.findProperty("versionNameOverride") as String?) ?: "0.6.1"
        // ./gradlew assembleDebug -PforceSabr fuerza streams SABR para probarlos.
        buildConfigField("boolean", "FORCE_SABR", (project.findProperty("forceSabr") != null).toString())
        // ./gradlew assembleDebug -PforceClient=WEB_REMIX fuerza un cliente que usa PoToken.
        buildConfigField("String", "FORCE_CLIENT", "\"${project.findProperty("forceClient") ?: ""}\"")
    }

    // Firma de publicación: se lee de ~/.luu-signing/signing.properties (fuera del repositorio).
    // Si no existe (p. ej. en otro equipo), o con -PdebugSign (para probar encima de una versión
    // de pruebas sin borrar datos), la release se firma con la clave de depuración.
    val signingFile = File(System.getProperty("user.home"), ".luu-signing/signing.properties")
    val luuSigning = if (signingFile.exists() && project.findProperty("debugSign") == null) {
        val props = Properties().apply { signingFile.inputStream().use { load(it) } }
        signingConfigs.create("luu") {
            storeFile = File(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    } else null

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = luuSigning ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/INDEX.LIST", "/META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)

    implementation(libs.innertubex)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.encoding)
    implementation(libs.ktor.serialization.json)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.guava)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.palette)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517") // org.json real (el de android.jar es solo un esqueleto)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
