import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Read machine-specific config (backend URL) from local.properties.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val backendBaseUrl: String = localProps.getProperty("BACKEND_BASE_URL") ?: "http://10.0.2.2:8080"
// Smartcar Connect redirect URI used by the add-vehicle flow (must match the dashboard).
val smartcarClientId: String = localProps.getProperty("SMARTCAR_CLIENT_ID") ?: ""
val smartcarRedirectUri: String = localProps.getProperty("SMARTCAR_REDIRECT_URI") ?: "sc$smartcarClientId://oauth"
// Shared key sent as X-App-Key to the backend (must match the backend's APP_API_KEY).
val appApiKey: String = localProps.getProperty("APP_API_KEY") ?: ""
// "live" connects real cars through Smartcar Connect; "simulated" uses Smartcar Simulator cars.
val smartcarMode: String = (localProps.getProperty("SMARTCAR_MODE") ?: "live").lowercase()

android {
    namespace = "com.smartgarage.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.smartgarage.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "BACKEND_BASE_URL", "\"$backendBaseUrl\"")
        buildConfigField("String", "SMARTCAR_CLIENT_ID", "\"$smartcarClientId\"")
        buildConfigField("String", "SMARTCAR_REDIRECT_URI", "\"$smartcarRedirectUri\"")
        buildConfigField("String", "APP_API_KEY", "\"$appApiKey\"")
        buildConfigField("String", "SMARTCAR_MODE", "\"$smartcarMode\"")
        // Plain HTTP only for local debug backends; release builds are HTTPS-only.
        manifestPlaceholders["usesCleartext"] = "false"

        // Scheme portion of the Smartcar redirect URI, for the manifest intent-filter.
        val scheme = smartcarRedirectUri.substringBefore("://").ifBlank { "sc" }
        manifestPlaceholders["smartcarRedirectScheme"] = scheme
    }

    buildTypes {
        debug {
            manifestPlaceholders["usesCleartext"] = "true"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    // Ktor client (talks to the SmartGarage backend)
    val ktor = "2.3.12"
    implementation("io.ktor:ktor-client-core:$ktor")
    implementation("io.ktor:ktor-client-okhttp:$ktor")
    implementation("io.ktor:ktor-client-content-negotiation:$ktor")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktor")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Smartcar Connect SDK (add-a-vehicle OAuth flow)
    implementation("com.smartcar.sdk:smartcar-auth:4.4.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
