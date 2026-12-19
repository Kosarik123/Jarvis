plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.example.jarvis"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.example.jarvis"
        minSdk = 23
        targetSdk = 33
        versionCode = 1
        versionName = "1.0"
    }

    // Для релизной подписи создайте keystore и раскомментируйте (НЕ debug-ключ, Sber его не принимает):
    // signingConfigs {
    //     create("release") {
    //         storeFile = file("release.keystore")
    //         storePassword = "ПАРОЛЬ"
    //         keyAlias = "taskcloser"
    //         keyPassword = "ПАРОЛЬ"
    //     }
    // }

    buildTypes {
        release {
            isMinifyEnabled = false
            // signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
