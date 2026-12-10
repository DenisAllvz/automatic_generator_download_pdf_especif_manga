plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

// A comunidade usa Firebase. O plugin só entra quando o google-services.json do projeto
// Firebase está em app/; sem ele o app compila e funciona, só sem a aba de amigos ligada.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

android {
    namespace = "com.denisallvz.mangamanager"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.denisallvz.mangamanager"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "3.4.1-android"
        ndk {
            // Python 3.13 no Android existe para processadores 64 bits.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("debug-sign.keystore")
            storePassword = "mangamanager"
            keyAlias = "mangamanager"
            keyPassword = "mangamanager"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// Os extratores do app desktop (pasta ../../app) entram no APK sem cópia manual.
val syncDesktopExtractors by tasks.registering(Sync::class) {
    from("../../app") {
        include("__init__.py", "models/**", "core/__init__.py", "core/exceptions.py", "core/security.py",
            "extractors/**", "infrastructure/__init__.py", "infrastructure/filesystem.py")
        exclude("**/__pycache__/**")
    }
    into(layout.buildDirectory.dir("desktop-python/app"))
}

chaquopy {
    defaultConfig {
        version = "3.13"
        pip {
            install("beautifulsoup4==4.13.4")
            install("certifi")
        }
    }
    sourceSets {
        getByName("main") {
            srcDir("src/main/python")
            srcDir(layout.buildDirectory.dir("desktop-python"))
        }
    }
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("PythonSources") }.configureEach {
    dependsOn(syncDesktopExtractors)
}
tasks.named("preBuild") { dependsOn(syncDesktopExtractors) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Comunidade: login Google (Credential Manager) + Firestore, plano grátis do Firebase.
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    // O Firebase troca o ListenableFuture por um pacote vazio; o WorkManager precisa da classe.
    implementation("com.google.guava:guava:33.3.1-android")
}
