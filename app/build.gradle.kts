import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    // Reads app/google-services.json (Firebase project "Smart key").
    id("com.google.gms.google-services")
}

// Read machine-specific config from local.properties.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
// Smartcar Connect redirect URI used by the add-vehicle flow (must match the dashboard).
val smartcarClientId: String = localProps.getProperty("SMARTCAR_CLIENT_ID") ?: ""
val smartcarRedirectUri: String = localProps.getProperty("SMARTCAR_REDIRECT_URI") ?: "sc$smartcarClientId://oauth"
// "live" connects real cars through Smartcar Connect; "simulated" uses Smartcar Simulator cars.
val smartcarMode: String = (localProps.getProperty("SMARTCAR_MODE") ?: "live").lowercase()
// Google Maps key, read by the Maps SDK from the manifest.
val mapsApiKey: String = localProps.getProperty("MAPS_API_KEY")?.trim() ?: ""

android {
    namespace = "com.smartgarage.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.smartgarage.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "SMARTCAR_CLIENT_ID", "\"$smartcarClientId\"")
        buildConfigField("String", "SMARTCAR_REDIRECT_URI", "\"$smartcarRedirectUri\"")
        buildConfigField("String", "SMARTCAR_MODE", "\"$smartcarMode\"")
        manifestPlaceholders["mapsApiKey"] = mapsApiKey

        // Scheme portion of the Smartcar redirect URI, for the manifest intent-filter.
        val scheme = smartcarRedirectUri.substringBefore("://").ifBlank { "sc" }
        manifestPlaceholders["smartcarRedirectScheme"] = scheme
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // For trying the app on a phone: as fast as release, signed with the debug key so it installs over a debug build.
        // Debug builds run Compose several times slower, which shows on weak phones.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    // Test builds prove themselves to App Check with a debug token, release builds with Play Integrity.
    sourceSets {
        getByName("debug").java.srcDir("src/appCheckDebug/java")
        getByName("fast").java.srcDir("src/appCheckDebug/java")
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/DEPENDENCIES"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Compose UI + Material 3 + adaptive
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material:material-icons-extended")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.8.4")

    // DataStore for settings
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Firebase: accounts, the backend (Cloud Functions) and push. BoM 34+ needs a newer Kotlin than this project uses.
    implementation(platform("com.google.firebase:firebase-bom:33.16.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-functions")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    debugImplementation("com.google.firebase:firebase-appcheck-debug")
    "fastImplementation"("com.google.firebase:firebase-appcheck-debug")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Google Map on the Drive tab and the phone's position for saved parking
    implementation("com.google.maps.android:maps-compose:6.4.1")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Smartcar Connect SDK (add-a-vehicle OAuth flow)
    implementation("com.smartcar.sdk:smartcar-auth:4.4.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
