plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ridetalk"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ridetalk"
        minSdk = 26
        targetSdk = 35
        // tools/release.py sets these two; a release goes out when they change on main
        versionCode = 13
        versionName = "0.2.11"
        buildConfigField("String", "UPDATE_URL", "\"https://github.com/muffifr/ridetalk/releases/latest/download/version.json\"")
    }

    // Updates only install over a copy signed with the same key, so releases are signed with one fixed key.
    // CI writes it from the repo's secrets (RIDETALK_KEYSTORE_B64 etc.); it is never committed.
    val keystore = System.getenv("RIDETALK_KEYSTORE")?.let { file(it) }
    signingConfigs {
        if (keystore != null && keystore.exists()) create("release") {
            storeFile = keystore
            storePassword = System.getenv("RIDETALK_STORE_PASSWORD")
            keyAlias = System.getenv("RIDETALK_KEY_ALIAS")
            keyPassword = System.getenv("RIDETALK_KEY_PASSWORD")
        }
    }
    buildTypes {
        release { signingConfig = signingConfigs.findByName("release") }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Screen tests render the real Compose UI on the JVM (Robolectric) and save PNGs to build/outputs/roborazzi
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("roborazzi.test.record", "true") }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // play-services pulls in an old Fragment; 1.3+ is needed for registerForActivityResult (release lint)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.nearby)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.json)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
