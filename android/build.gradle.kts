// Pluginurile se declară aici o singură dată; modulul `app` le aplică.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    // Pus pe classpath; `app` îl aplică doar dacă există app/google-services.json.
    alias(libs.plugins.google.services) apply false
}
