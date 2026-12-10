plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.webmair.biolock"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.webmair.biolock"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        // Keep only the ABI phones actually use (Tecno Spark 30C and modern phones
        // are arm64). This drops the x86 emulator libraries and shrinks the APK a lot.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildFeatures {
        viewBinding = true
    }

    // Keep the .tflite model uncompressed so TFLite can memory-map it.
    androidResources {
        noCompress += "tflite"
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
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.activity:activity-ktx:1.9.1")

    // Fingerprint / device biometric (real-time sensor scan)
    implementation("androidx.biometric:biometric:1.1.0")

    // Live camera
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    // On-device face detection (finds + crops the face in the live frame)
    implementation("com.google.mlkit:face-detection:16.1.7")

    // Face recognition embeddings (MobileFaceNet .tflite)
    implementation("org.tensorflow:tensorflow-lite:2.14.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
