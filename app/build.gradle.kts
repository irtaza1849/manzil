plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.irtaza.manzil"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.irtaza.manzil"
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "3.0.1"
    }

    // Same key as version 0.1.0 (the standard Android debug key), so updates install over it and keep progress.
    // A backup copy lives in D:\\Irtaza\\softwares\\keys. Losing it means friends must uninstall before updating.
    signingConfigs {
        create("manzil") {
            storeFile = file("D:/Irtaza/softwares/keys/manzil-signing.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key for now so friends can install the APK directly.
            signingConfig = signingConfigs.getByName("manzil")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // Lessons and courses live in /content as JSON, separate from the code.
    sourceSets {
        getByName("main") {
            assets.srcDir("../content")
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // Reads the key QR shown by Manzil Studio (core only: no camera library, the phone's camera app takes the photo).
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub in JVM unit tests, so the real one is used there.
    testImplementation("org.json:json:20240303")
}
