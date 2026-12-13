plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.weatherwall"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.weatherwall"
        minSdk = 26
        targetSdk = 34
        val vc = (project.findProperty("vc") as String?)?.toInt() ?: 1
        versionCode = vc
        versionName = "1.$vc"
    }
    signingConfigs {
        create("main") {
            storeFile = file("app.keystore")
            storePassword = "android"
            keyAlias = "app"
            keyPassword = "android"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("main") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.core:core-ktx:1.13.1")
}
