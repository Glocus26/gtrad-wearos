import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Signature : keystores/keystore.properties (hors git). Debug ET release sont signés avec la
// même clé : l'un s'installe par-dessus l'autre sans désinstaller (ni perdre l'historique).
val keystoreDir = rootProject.file("keystores")
val keystoreProps = Properties().apply {
    val f = File(keystoreDir, "keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val projectStoreFile: File? = keystoreProps.getProperty("storeFile")
    ?.let { File(keystoreDir, File(it).name) }
    ?.takeIf { it.exists() }

// Clé de l'API Google Cloud Translation (voir README) : apikey.properties, hors git.
// Sans ce fichier l'app se compile quand même ; la clé se saisit alors sur la montre.
val apiKeyProps = Properties().apply {
    val f = rootProject.file("apikey.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val bundledApiKey: String = (apiKeyProps.getProperty("apiKey") ?: "").trim()

// Page web ouverte sur le téléphone pour y coller la clé : docs/index.html, publiée par GitHub
// Pages (-PkeyPageUrl=… pour en essayer une autre). Vide : la montre ne propose pas la saisie
// sur le téléphone.
val keyPageUrl: String =
    (providers.gradleProperty("keyPageUrl").orNull ?: "https://glocus26.github.io/gtrad-wearos/").trim()

android {
    namespace = "com.ddc.wear.translate"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ddc.wear.translate"
        // Wear OS 3 (API 30) minimum ; la Pixel Watch 2 est sortie sous Wear OS 4 (API 33).
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "CLOUD_API_KEY", "\"$bundledApiKey\"")
        buildConfigField("String", "KEY_PAGE_URL", "\"$keyPageUrl\"")
    }

    signingConfigs {
        if (projectStoreFile != null) {
            create("project") {
                storeFile = projectStoreFile
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("project")?.let { signingConfig = it }
            // -PminifyDebug : fait passer la version de démo par R8, comme la release, pour
            // vérifier sur émulateur que rien d'utile n'est supprimé.
            if (providers.gradleProperty("minifyDebug").isPresent) {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    "proguard-rules.pro",
                )
            }
        }
        release {
            signingConfig = signingConfigs.findByName("project")
            // Les montres sont en ARM : inutile d'embarquer le code natif de ML Kit pour x86.
            ndk {
                abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.maxHeapSize = "1536m"
            }
        }
    }

    packaging {
        resources {
            // Les deux archives de Kuromoji portent chacune leur licence.
            pickFirsts += listOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/CONTRIBUTORS.md")
        }
    }

    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    testImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.input)
    implementation(libs.wear.phone.interactions)

    // Tuile et complication
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.expression)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.complications)
    implementation(libs.androidx.concurrent.futures)

    // Traduction hors connexion : les modèles embarqués de Google (ML Kit)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)

    // Romanisation : le japonais se lit avec un dictionnaire (les autres écritures avec ICU, dans Android)
    implementation(libs.kuromoji.ipadic)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.wear.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    debugImplementation(libs.wear.tiles.renderer)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
}
