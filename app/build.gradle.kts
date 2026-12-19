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
        versionCode = 3
        versionName = "0.3"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
