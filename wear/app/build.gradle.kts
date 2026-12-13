import java.util.Properties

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

    // Firma fija para que cada APK nuevo se instale encima del anterior sin desinstalar.
    // Los datos salen de keystore.properties (raíz del repo, fuera de git) o de variables de entorno EKO_*.
    val firma = Properties().apply {
        val f = rootProject.file("../keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun firmaDato(k: String): String? = (firma.getProperty(k) ?: System.getenv("EKO_" + k.uppercase()))?.takeIf { it.isNotBlank() }
    val hayFirma = firmaDato("storeFile") != null && firmaDato("storePassword") != null
    signingConfigs {
        if (hayFirma) create("eko") {
            storeFile = rootProject.projectDir.parentFile.resolve(firmaDato("storeFile")!!)
            storePassword = firmaDato("storePassword")
            keyAlias = firmaDato("keyAlias") ?: "eko"
            keyPassword = firmaDato("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (hayFirma) signingConfig = signingConfigs.getByName("eko")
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
            "hat-santa.webp", "hat-pumpkin.webp", "hat-party.webp", "glasses.webp",
            // regalos y tesoros
            "parcel.webp", "fx-spark.webp", "hat-crown.webp", "bowtie.webp", "medal.webp", "balloon.webp", "seed.webp", "wand.webp",
            "deco-trophy.webp", "juggle-ball.webp", "hat-witch.webp", "cape-vampire.webp", "hat-elf.webp", "hat-antler.webp", "nose.webp")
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
    // tarjeta (tile) y complicación de la esfera
    implementation("androidx.wear.tiles:tiles:1.3.0")
    implementation("androidx.wear.protolayout:protolayout:1.1.0")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation("androidx.concurrent:concurrent-futures:1.2.0")
    // esfera propia de Eko
    implementation("androidx.wear.watchface:watchface:1.2.1")
}
