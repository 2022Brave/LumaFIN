plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.lumafin.app"
    compileSdk = 36
    defaultConfig {
        // Keep the original application ID to retain app-private data on same-signer upgrades.
        applicationId = "com.lumastats.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 37
        versionName = "0.30.0"
    }
    buildTypes {
        // Side-by-side owner QA: release-style rendering, disposable debug signing,
        // distinct Android sandbox. Never signed or published by the OTA job.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += listOf("release")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.core:core:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.ui:ui:1.9.4")
    implementation("androidx.compose.foundation:foundation:1.9.4")
    testImplementation("junit:junit:4.13.2")
}
