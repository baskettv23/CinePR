import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Claves de API desde secrets.properties (ignorado por git). Si falta, la app compila igual y las pide en Ajustes.
val secrets = Properties().apply {
    val file = rootProject.file("secrets.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun secret(name: String): String {
    val value = secrets.getProperty(name).orEmpty().trim()
    return if (value.startsWith("TU_CLAVE")) "" else value
}

// GitHub Actions pasa -PappVersionCode=<número de ejecución>; en local vale 1.
val appVersionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "com.cinepr.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cinepr.app"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = "1.0.$appVersionCode"

        buildConfigField("String", "TMDB_API_KEY", "\"${secret("TMDB_API_KEY")}\"")
        buildConfigField("String", "OMDB_API_KEY", "\"${secret("OMDB_API_KEY")}\"")
        // Repositorio donde el botón de actualizar busca versiones nuevas.
        buildConfigField("String", "GITHUB_REPO", "\"baskettv23/CinePR\"")
        // Se pueden cambiar con -PtmdbBaseUrl y -PtmdbImageUrl para probar contra un servidor simulado.
        buildConfigField("String", "TORBOX_URL", "\"${findProperty("torboxUrl") ?: "https://api.torbox.app/v1/api/"}\"")
        buildConfigField("String", "KAPTAIN_URL", "\"${findProperty("kaptainUrl") ?: "https://raw.githubusercontent.com/ImKaptain/nuvio-assets/HEAD/nuvio-share-hub/collections/nuvio_mega_collection.json"}\"")
        buildConfigField("String", "DIRECTORY_URL", "\"${findProperty("directoryUrl") ?: "https://stremio-addons.net/api/addon_catalog/all/stremio-addons.net.json https://api.strem.io/addonscollection.json"}\"")
        buildConfigField("String", "CINEMA_URL", "\"${findProperty("cinemaUrl") ?: "https://home.caribbeancinemas.com/barceloneta/"}\"")
        buildConfigField("String", "SPORTS_URL", "\"${findProperty("sportsUrl") ?: "https://site.api.espn.com/apis/site/v2/sports/"}\"")
        buildConfigField("String", "TMDB_BASE_URL", "\"${findProperty("tmdbBaseUrl") ?: "https://api.themoviedb.org/3/"}\"")
        buildConfigField("String", "TMDB_IMAGE_URL", "\"${findProperty("tmdbImageUrl") ?: "https://image.tmdb.org/t/p/"}\"")
    }

    val keystoreFile = rootProject.file("keystore/cinepr.jks")
    val keystorePassword: String? = System.getenv("CINEPR_STORE_PASSWORD")
    val hasReleaseKey = keystoreFile.exists() && !keystorePassword.isNullOrBlank()
    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = System.getenv("CINEPR_KEY_ALIAS") ?: "cinepr"
                keyPassword = System.getenv("CINEPR_KEY_PASSWORD") ?: keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sin llave propia se firma con la de depuración: vale para probar, no para publicar.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":metadata"))
    implementation(project(":debrid"))
    implementation(project(":torrent"))
    implementation(project(":sources"))
    implementation(project(":player"))
    implementation(project(":updater"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.work.runtime)
    implementation(libs.zxing.core)
}
