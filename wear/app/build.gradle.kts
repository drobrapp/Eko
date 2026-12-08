plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Eko para el reloj (Wear OS). Código propio, separado del Eko del móvil.
// Mismo applicationId y misma firma que el móvil: así, más adelante, reloj y móvil podrán hablar entre ellos.
android {
    namespace = "app.drobr.eko.watch"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.drobr.eko"
        minSdk = 30
        targetSdk = 34
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "reloj-0.1.$run"
    }

    signingConfigs {
        create("eko") {
            storeFile = rootProject.file("../android/app/eko-movil.keystore")
            storePassword = "eko-movil"
            keyAlias = "eko"
            keyPassword = "eko-movil"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("eko")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
