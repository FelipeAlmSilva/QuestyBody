plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.felpipi.questfbt"
    compileSdk = 34
    defaultConfig {
        applicationId = "dev.felpipi.questfbt"
        minSdk = 29
        targetSdk = 32
        versionCode = 6
        versionName = "0.6"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
