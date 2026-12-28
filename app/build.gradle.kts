import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.sqlDelight)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.parcelize)
    alias(libs.plugins.aboutlibraries)
}

// Load keystore properties
val keystoreProperties = Properties().apply {
    val keystorePropertiesFile = rootProject.file("keystore.properties")
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// Load local properties
val localProperties = Properties().apply {
    val propertiesFile = rootProject.file("local.properties")
    if (propertiesFile.exists()) {
        propertiesFile.inputStream().use { load(it) }
    }
}

kotlin {
    jvmToolchain(21)
}

android {
    namespace = "es.pile"
    compileSdk = 37

    defaultConfig {
        applicationId = "es.pile"
        minSdk = 28
        targetSdk = 37
        versionCode = 24
        versionName = "1.2.12"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("foss") {
            dimension = "distribution"

            resValue("string", "google_drive_client_id", "")

        }
        create("full") {
            dimension = "distribution"

            val googleDriveClientId = localProperties.getProperty("google.drive.client.id") ?: ""
            resValue("string", "google_drive_client_id", googleDriveClientId)

            ndk.debugSymbolLevel = "FULL" // todo check
        }
    }

    signingConfigs {
        create("release") {
            if (keystoreProperties["storeFile"] != null) {
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            if (keystoreProperties["storeFile"] != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "Pile (Debug)")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        resValues = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "/assets/dexopt/*"
        }
    }

    dependenciesInfo { // For kdroid key
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    // DataStore
    implementation(libs.androidx.datastore)

    // Security
    implementation(libs.androidx.biometric)

    //Work manager
    implementation(libs.androidx.work.runtime.ktx)

    // Navigation 3
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)


    // Compose
    implementation(libs.androidx.material3alpha)

    // Compose BOM (alinear versiones)
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

    // Compose
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.activity)

    // Preview & Tooling
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // Unit tests
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlin.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.ui.test.junit4)

    // Lifecycle
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Koin
    implementation(libs.koin.core)
    implementation(libs.koin.android)
    implementation(libs.koin.workmanager)
    implementation(libs.koin.compose)

    // SQL Delight Driver and Extension
    implementation(libs.sqlDelight.android.driver)
    implementation(libs.sqlDelight.coroutines.extensions)

    // Serialization
    implementation(libs.kotlinx.serialization.json)

    // Coroutines Play Services
    implementation(libs.kotlinx.coroutines.play.services)

    // ExifInterface
    implementation(libs.androidx.exifinterface)

    // Reorderable List
    implementation(libs.reorderable.list)

    implementation(libs.aboutlibraries)

    // Crop images - My fork
    implementation(libs.crop.kit)

    // ONNX Runtime
    implementation(libs.onnxruntime.android)

    // Logging
    implementation(libs.napier)

    // LLM Litert
    implementation(libs.litertlm.android) {
        exclude(group = "com.google.android.play")
    }

    // Google Drive & Auth (Full flavor only)
    "fullImplementation"(libs.google.play.services.auth)
    "fullImplementation"(libs.androidx.credentials)
    "fullImplementation"(libs.androidx.credentials.play.services.auth)
    "fullImplementation"(libs.googleid)
    "fullImplementation"(libs.google.api.services.drive) {
        exclude(group = "org.apache.httpcomponents")
    }
    "fullImplementation"(libs.google.api.client.android)

    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
}


sqldelight {
    databases {
        create("Database") {
            packageName.set("es.pile")
        }
    }
}

// Deactivate the generation of ART profiles for FOSS variants
tasks.whenTaskAdded {
    val taskName = name.lowercase()
    if (taskName.contains("foss") && taskName.contains("artprofile")) {
        enabled = false
    }
}