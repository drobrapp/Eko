import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.drobr.eko"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.drobr.eko"
        minSdk = 26
        targetSdk = 34
        // En GitHub, cada compilación lleva el número de «prueba» (android-N) como versión: así la app sabe si hay una más nueva
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "0.1.$run"
        // La versión del Eko de escritorio (la que usa su código para las novedades y el saludo de «me he actualizado»)
        val desk = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(rootProject.file("../src-tauri/tauri.conf.json").readText())?.groupValues?.get(1) ?: "0.0.0"
        buildConfigField("String", "DESK_VERSION", "\"$desk\"")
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
    buildFeatures { buildConfig = true }
    // Arte y catálogos compartidos con el Eko de escritorio (src/): se copian al compilar, sin duplicarlos en el repo
    sourceSets["main"].assets.srcDir(layout.buildDirectory.get().asFile.resolve("pcAssets"))
    sourceSets["main"].res.srcDir(layout.buildDirectory.get().asFile.resolve("pcRes"))
}

// Iconos del menú «Ropa»: los mismos gorros del PC, con nombre de recurso de Android (hat-witch.webp → eko_acc_witch)
val pcRes = tasks.register<Copy>("pcRes") {
    from(rootProject.file("../src/art")) {
        include("hat-*.webp", "cape-vampire.webp", "scarf.webp")
        rename { "eko_acc_" + it.removeSuffix(".webp").removePrefix("hat-").replace("-", "_") + ".webp" }
    }
    into(layout.buildDirectory.get().asFile.resolve("pcRes/drawable-nodpi"))
}

val pcAssets = tasks.register<Copy>("pcAssets") {
    from(rootProject.file("../src")) {
        include("expr.js", "evo-art.js")
        into("eko")
    }
    from(rootProject.file("../src/art")) {
        include("hat-*.webp", "cape-vampire.webp", "scarf.webp", "nose.webp", "sprout*.webp", "wand.webp", "fx-puff.webp",
            // objetos de un rato (los mismos dibujos que en el PC)
            "mug.webp", "book.webp", "glasses.webp", "hp-band.webp", "hp-cupL.webp", "hp-cupR.webp", "nightcap.webp", "popcorn.webp",
            "camera.webp", "brush.webp", "bowtie.webp", "umbrella.webp", "box.webp")
        into("eko/art")
    }
    // Lo que se ve por la ventana de su casa (cielo del valle del PC)
    from(rootProject.file("../src/art/valley")) {
        include("hills-far.webp", "hills-mid.webp", "cloud.webp", "sun.webp", "moon.webp")
        into("eko/art/valley")
    }
    // Iconos de arcilla del PC para la casa (barra de necesidades y botones)
    from(rootProject.file("../src/art")) {
        include("cat-care.webp", "cat-play.webp", "cat-wardrobe.webp", "ic-hand.webp", "ic-note.webp", "ic-settings.webp")
        into("eko/art/ui")
    }
    into(layout.buildDirectory.get().asFile.resolve("pcAssets"))
}
tasks.named("preBuild") { dependsOn(pcAssets, pcRes) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    // Lector de QR de Google (para conectar con el PC): no pide permiso de cámara
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
