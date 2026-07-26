plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val nexusSigningKeystorePath = System.getenv("NEXUS_SIGNING_KEYSTORE_PATH")
val nexusSigningPassword = System.getenv("NEXUS_SIGNING_PASSWORD")

android {
    namespace = "io.nexusassistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.nexusassistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "0.5.2-any-network-download"

        testInstrumentationRunner = "android.app.Instrumentation"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (!nexusSigningKeystorePath.isNullOrBlank() &&
            !nexusSigningPassword.isNullOrBlank()
        ) {
            create("nexusRelease") {
                storeFile = file(nexusSigningKeystorePath)
                storePassword = nexusSigningPassword
                keyAlias = "nexus-assistant-release"
                keyPassword = nexusSigningPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("nexusRelease")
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
