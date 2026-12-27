plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.adityaaravind.needledrop"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.adityaaravind.needledrop"
        minSdk = 28 // Fire OS 7
        targetSdk = 34
        versionCode = 2
        versionName = "1.0"
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${property("spotifyClientId")}\"")
    }

    signingConfigs {
        // Spotify checks this key's SHA-1, so debug and release builds share one key. The file stays out of git.
        create("sideload") {
            storeFile = rootProject.file("sideload.keystore")
            storePassword = "needledrop"
            keyAlias = "needledrop"
            keyPassword = "needledrop"
        }
    }

    // Without the key file, builds fall back to this computer's own debug key and its SHA-1.
    val key = signingConfigs[if (rootProject.file("sideload.keystore").exists()) "sideload" else "debug"]
    buildTypes {
        debug { signingConfig = key }
        release {
            signingConfig = key
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}

dependencies {
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation("com.google.code.gson:gson:2.11.0") // needed by the Spotify library

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.palette:palette:1.0.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // android.jar only ships stubs of org.json
}
