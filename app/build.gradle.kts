plugins {
    id("com.android.application")
}

android {
    namespace = "de.lion.webshortcut"
    compileSdk = 34

    defaultConfig {
        applicationId = "de.lion.glitch"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        resValue("string", "app_name", "Glitch")
    }
}
