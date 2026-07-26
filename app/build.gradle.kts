plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.nexusassistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.nexusassistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.4.1-voice-download-fallback"

        testInstrumentationRunner = "android.app.Instrumentation"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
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

    kotlinOptions {
        jvmTarget = "17"
    }

    androidResources {
        noCompress += listOf("onnx", "bin", "model")
    }
}

dependencies {
    implementation(files("libs/sherpa-onnx-1.13.4.aar"))
    testImplementation(kotlin("test"))
}
