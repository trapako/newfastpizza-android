import java.util.Properties

plugins {
    id("com.android.application") version "8.11.1"
    id("org.jetbrains.kotlin.android") version "2.2.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0"
}

val localSettings = Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) localFile.inputStream().use(::load)
}
val mapKitKey = localSettings.getProperty("MAPKIT_API_KEY", "").trim()
require(mapKitKey.isEmpty() || mapKitKey.matches(Regex("[A-Za-z0-9_-]+"))) {
    "MAPKIT_API_KEY contains unexpected characters"
}
val withMapKit = mapKitKey.isNotEmpty() || providers.gradleProperty("compileMapKit").orNull == "true"

android {
    namespace = "ru.newfastpizza.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.newfastpizza.android"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "MAPKIT_API_KEY", "\"" + mapKitKey + "\"")
    }
    sourceSets.getByName("main").java.srcDir(if (withMapKit) "src/mapkit/kotlin" else "src/noMapkit/kotlin")
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation:1.8.3")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    if (withMapKit) implementation("com.yandex.android:maps.mobile:4.45.0-lite")
}
