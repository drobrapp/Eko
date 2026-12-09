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
    // Arte del valle del PC (src/art): se copia al compilar, sin duplicarlo en el repo
    sourceSets["main"].assets.srcDir(layout.buildDirectory.get().asFile.resolve("pcAssets"))
}

val pcAssets = tasks.register<Copy>("pcAssets") {
    from(rootProject.file("../src/art/valley")) {
        include("hills-far.webp", "hills-mid.webp", "ground.webp", "cloud.webp", "sun.webp", "moon.webp",
            "house.webp", "lamp.webp", "bush.webp")
        into("art")
    }
    from(rootProject.file("../src/art")) {
        include("scarf.webp", "cookie.webp", "ball.webp", "fx-heart.webp", "hp-band.webp", "hp-cupL.webp", "hp-cupR.webp", "fx-note.webp", "mug.webp", "book.webp", "popcorn.webp", "umbrella.webp", "nightcap.webp",
            "hat-santa.webp", "hat-pumpkin.webp", "hat-party.webp")
        into("art")
    }
    // la habitación de la casa (la misma del Eko del móvil)
    from(rootProject.file("../android/app/src/main/assets/eko/art")) {
        include("casa-vertical.webp")
        into("art")
    }
    into(layout.buildDirectory.get().asFile.resolve("pcAssets"))
}
tasks.named("preBuild") { dependsOn(pcAssets) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
