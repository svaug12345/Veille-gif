plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.svaug.veillegif"
    compileSdk = 36   // Android 16

    defaultConfig {
        applicationId = "com.svaug.veillegif"
        minSdk = 26          // Android 8 minimum
        targetSdk = 36
        // ⚠️ À augmenter à CHAQUE mise à jour (versionCode +1, versionName au choix)
        versionCode = 4
        versionName = "0.3.0"
    }

    // Clé de signature fixe : indispensable pour installer une mise à jour
    // par-dessus l'ancienne version sans tout désinstaller (et sans perdre ses réglages).
    signingConfigs {
        create("release") {
            storeFile = file("veillegif.jks")
            storePassword = "veillegif"
            keyAlias = "veillegif"
            keyPassword = "veillegif"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        buildConfig = true   // pour afficher la version dans les réglages
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
    // OkHttp : requêtes web (fichier des sorties sur GitHub, API Claude, vérification des mises à jour)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Coil : télécharge et affiche les images des sorties (avec mise en mémoire automatique)
    implementation("io.coil-kt:coil:2.7.0")
    // osmdroid : la carte (fonds OpenStreetMap, gratuits et sans clé à demander)
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
