plugins {
    id("com.android.application")
}

val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "de.lion.webshortcut"
    compileSdk = 34

    defaultConfig {
        applicationId = "de.lion.glitch.assistant"
        minSdk = 24
        targetSdk = 34
        versionCode = 10 + runNumber
        versionName = "3.$runNumber"
        resValue("string", "app_name", "Albert")
    }
}
