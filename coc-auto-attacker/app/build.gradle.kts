plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.arceas.cocauto"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.arceas.cocauto"
        minSdk = 30            // AccessibilityService.takeScreenshot needs API 30+
        targetSdk = 35         // Android 15
        versionCode = 1
        versionName = "0.1.0"
    }

    // Fixed keystore so every CI build is signed with the same key (updates install over each other).
    // It is a throw-away sideload key, not a secret.
    signingConfigs {
        create("stable") {
            storeFile = file("debug-stable.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("stable") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("stable")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}
