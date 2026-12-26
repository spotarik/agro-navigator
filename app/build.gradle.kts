import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The key must stay the same, otherwise an update cannot be installed over the old version.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) }
}

// The owner's MapTiler key for detailed satellite pictures; without it the 10 m mosaic is used.
val mapKeyFile = rootProject.file("maptiler.properties")
val mapKeyProps = Properties().apply {
    if (mapKeyFile.exists()) mapKeyFile.inputStream().use { load(it) }
}

android {
    namespace = "ua.agronavigator"
    compileSdk = 36

    defaultConfig {
        applicationId = "ua.agronavigator"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "0.9"
        // For the emulator: ./gradlew assembleRelease -Pemulator [-PtileHost=http://127.0.0.1:8000]
        val tileHost = project.findProperty("tileHost") as String? ?: "https://tiles.openfreemap.org"
        buildConfigField("String", "TILE_HOST", "\"$tileHost\"")
        val satelliteHost = project.findProperty("satelliteHost") as String? ?: "https://e.tiles.maps.eox.at"
        buildConfigField("String", "SATELLITE_HOST", "\"$satelliteHost\"")
        val mapTilerHost = project.findProperty("mapTilerHost") as String? ?: "https://api.maptiler.com"
        buildConfigField("String", "MAPTILER_HOST", "\"$mapTilerHost\"")
        buildConfigField("String", "MAP_KEY", "\"${mapKeyProps.getProperty("key", "")}\"")
        val updateUrl = project.findProperty("updateUrl") as String?
            ?: "https://api.github.com/repos/spotarik/agro-navigator/releases/latest"
        buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
        manifestPlaceholders["cleartext"] = tileHost.startsWith("http:")
        ndk {
            abiFilters += if (project.hasProperty("emulator")) listOf("x86_64") else listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release { signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug") }
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-ktx:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
