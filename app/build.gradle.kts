plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.coldchocolate.strido"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.coldchocolate.strido"
        base.archivesName.set("Strido")
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1-demo"
        ndk { abiFilters += "arm64-v8a" }
    }

    // Two builds of the same app: "lite" has no language model (the user can add one),
    // "ai" carries the model file inside the APK so the AI note works offline from first launch.
    flavorDimensions += "model"
    productFlavors {
        create("lite") {
            dimension = "model"
            buildConfigField("boolean", "BUNDLED_MODEL", "false")
        }
        create("ai") {
            dimension = "model"
            versionNameSuffix = "-ai"
            buildConfigField("boolean", "BUNDLED_MODEL", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Demo builds are signed with the debug key so they install straight from the APK.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        noCompress += "task"
    }
}

dependencies {
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    implementation("com.google.mediapipe:tasks-vision:0.10.26.1")
    // On-device language model for the progress note. The model file is imported by the user, never downloaded.
    implementation("com.google.mediapipe:tasks-genai:0.10.27")

    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")

    testImplementation("junit:junit:4.13.2")
}
