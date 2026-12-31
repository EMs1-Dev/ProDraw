plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Chiave di rilascio letta dalle variabili d'ambiente; senza, la build locale usa la chiave di debug.
val releaseKeystore = System.getenv("RELEASE_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.enricomika.prodraw"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.enricomika.prodraw"
        minSdk = 29
        targetSdk = 37
        versionCode = 20
        versionName = "0.20"
        testInstrumentationRunner = "com.enricomika.prodraw.ItalianRunner"
    }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // Il server WebDAV finto serve sia ai test sul computer sia a quelli sul dispositivo.
    sourceSets { getByName("test").kotlin.srcDir("src/sharedTest/java"); getByName("androidTest").kotlin.srcDir("src/sharedTest/java") }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    // Stima dove andrà la penna nel prossimo fotogramma: riduce il ritardo percepito.
    implementation("androidx.input:input-motionprediction:1.0.0")

    // Realtà aumentata: facoltativa, usa Google Play Services for AR se il dispositivo lo supporta.
    implementation("com.google.ar:core:1.58.0")

    // Copia su un server WebDAV: servono PROPFIND e MKCOL, che la libreria di sistema non sa fare.
    implementation("com.squareup.okhttp3:okhttp:5.5.1")

    testImplementation("junit:junit:4.13.2")
    // Sul computer la versione di Android di org.json è solo un guscio vuoto.
    testImplementation("org.json:json:20251224")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
