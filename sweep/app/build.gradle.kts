plugins { id("com.android.application") }

android {
    namespace = "com.arceas.sweep"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.arceas.sweep"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }
    buildTypes {
        release {
            // Signed with the debug key so it installs. CI makes a new key every run, so an update
            // needs the old copy uninstalled first.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    lint {
        abortOnError = true
        // only the checks that catch code a real phone would crash on
        checkOnly += listOf("NewApi", "MissingPermission", "WrongConstant", "Range", "ResourceType")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
