import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ro.vatra.spike"
    compileSdk = 36

    defaultConfig {
        applicationId = "ro.vatra.spike"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1-spike-s1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Fără dependențe: doar API-urile platformei (View-uri, RoleManager, AudioRecord, telecom).
