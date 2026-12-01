plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.offlinemsg"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kihra.nearme"
        minSdk = 31
        targetSdk = 35
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = run          // rises every CI build => each APK installs as an update
        versionName = "0.$run"
    }

    // One permanent key (keystore/msgr.jks, injected from a GitHub secret) => every build updates the last.
    val ks = rootProject.file("keystore/msgr.jks")
    signingConfigs {
        create("shared") {
            if (ks.exists()) {
                storeFile = ks; storePassword = "msgrpass"; keyAlias = "msgr"; keyPassword = "msgrpass"
            }
        }
    }
    buildTypes {
        debug { if (ks.exists()) signingConfig = signingConfigs.getByName("shared") }
        release {
            isMinifyEnabled = false
            if (ks.exists()) signingConfig = signingConfigs.getByName("shared")
        }
    }

    buildFeatures { compose = true; buildConfig = true }

    // live = the real app (com.kihra.nearme). a/b = side-by-side test installs for one-phone loopback.
    flavorDimensions += "slot"
    productFlavors {
        create("live") {
            dimension = "slot"
            resValue("string", "app_name", "nearMe")
            buildConfigField("int", "LISTEN_PORT", "47001")
            buildConfigField("int", "PEER_PORT", "47002")
        }
        create("a") {
            dimension = "slot"
            applicationIdSuffix = ".a"
            resValue("string", "app_name", "nearMe A")
            buildConfigField("int", "LISTEN_PORT", "47001")
            buildConfigField("int", "PEER_PORT", "47002")
        }
        create("b") {
            dimension = "slot"
            applicationIdSuffix = ".b"
            resValue("string", "app_name", "nearMe B")
            buildConfigField("int", "LISTEN_PORT", "47002")
            buildConfigField("int", "PEER_PORT", "47001")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.crypto.tink:tink-android:1.15.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
}
