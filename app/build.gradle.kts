plugins {
    id("com.android.application")
}

android {
    namespace = "de.lion.webshortcut"
    compileSdk = 34

    defaultConfig {
        applicationId = "de.lion.glitch.assistant"
        minSdk = 24
        targetSdk = 34
        versionCode = 3
        versionName = "3.0"
        resValue("string", "app_name", "Glitch")
    }
}
