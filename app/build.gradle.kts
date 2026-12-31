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
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1) + runNumber
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "1")
        resValue("string", "app_name", "Albert")
    }
}
