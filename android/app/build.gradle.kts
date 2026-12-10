plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

android {
    namespace = "com.denisallvz.mangamanager"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.denisallvz.mangamanager"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "3.0.1-android"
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
}
