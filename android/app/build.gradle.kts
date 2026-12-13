import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Firebase: pluginul se aplică doar dacă fișierul există (nu e în git; vine de la om la om).
// Fără el, aplicația merge pe polling (vezi ro.vatra.core.push.Push).
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// Adresa backend-ului, FĂRĂ /v1 (Net adaugă /v1/). Implicit: localhost + adb reverse.
val vatraBaseUrl: String = (findProperty("vatra.baseUrl") as String? ?: "http://localhost:8000")
    .trim()
    .trimEnd('/')
require(vatraBaseUrl.startsWith("http://") || vatraBaseUrl.startsWith("https://")) {
    "vatra.baseUrl trebuie să înceapă cu http:// sau https:// (primit: '$vatraBaseUrl')"
}
require(!vatraBaseUrl.endsWith("/v1")) {
    "vatra.baseUrl se dă fără /v1 (primit: '$vatraBaseUrl'); aplicația adaugă singură /v1/"
}

android {
    namespace = "ro.vatra"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "ro.vatra"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "BASE_URL", "\"$vatraBaseUrl\"")
        // Doar varianta tv o face true: scutul închide și YouTube-ul din afara aplicației (ShieldRules).
        buildConfigField("boolean", "TV", "false")
        // ML Kit aduce câte ~11 MB de cod nativ pe ABI; x86 pe 32 de biți nu ne trebuie.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // Aceeași aplicație, două variante: telefonul (src/main) și televizorul (src/tv adaugă și scoate).
    flavorDimensions += "device"
    productFlavors {
        create("phone") { dimension = "device" }
        create("tv") {
            dimension = "device"
            buildConfigField("boolean", "TV", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    // Capturile ecranelor, fără telefon: ./gradlew :app:testPhoneDebugUnitTest → app/build/capturi/
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.maxHeapSize = "1g"
            }
        }
    }

    lint {
        // Versiunile sunt fixate intenționat (compatibile cu AGP 8.13 + compileSdk 36); vezi libs.versions.toml.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    // Logarea HTTP doar în debug (nivel BASIC: fără corpuri, fără antete).
    debugImplementation(libs.okhttp.logging)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    // ML Kit, modelul latin inclus în APK (fără descărcare la prima folosire).
    implementation(libs.mlkit.text.recognition)
    // Conectarea cu QR: televizorul desenează codul (ZXing, doar codarea), telefonul îl scanează cu scanerul
    // Google Play (fără permisiunea camerei: imaginea nu ajunge la aplicație, doar textul codului).
    implementation(libs.zxing.core)
    implementation(libs.code.scanner)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
