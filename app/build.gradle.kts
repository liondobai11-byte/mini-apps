plugins {
    id("com.android.application")
}

android {
    namespace = "de.lion.webshortcut"
    compileSdk = 34

    defaultConfig {
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        buildConfig = true
    }

    flavorDimensions += "site"
    productFlavors {
        create("youtube") {
            dimension = "site"
            applicationId = "de.lion.web.youtube"
            resValue("string", "app_name", "YouTube")
            buildConfigField("String", "TARGET_URL", "\"https://m.youtube.com\"")
        }
        create("amazon") {
            dimension = "site"
            applicationId = "de.lion.web.amazon"
            resValue("string", "app_name", "Amazon")
            buildConfigField("String", "TARGET_URL", "\"https://www.amazon.de\"")
        }
        create("github") {
            dimension = "site"
            applicationId = "de.lion.web.github"
            resValue("string", "app_name", "GitHub")
            buildConfigField("String", "TARGET_URL", "\"https://github.com\"")
        }
    }
}
