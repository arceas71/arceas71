// Test fixture only, never released: an empty app with permissions Sweep should flag.
plugins { id("com.android.application") }

android {
    namespace = "com.arceas.sweeptestapp"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.arceas.sweeptestapp"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
}
