plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val build = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.tablebots"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.tablebots"
        minSdk = 24
        targetSdk = 35
        versionCode = build
        versionName = "0.1.$build"
    }
    // The signing key only ever lives in GitHub Actions secrets.
    val store = System.getenv("SIGNING_KEYSTORE_PATH")
    val hasKey = !store.isNullOrEmpty() && file(store).exists()
    signingConfigs {
        if (hasKey) create("release") {
            storeFile = file(store!!)
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (hasKey) "release" else "debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    lint { abortOnError = true; disable += setOf("GradleDependency", "NewerVersionAvailable", "OldTargetApi", "AndroidGradlePluginVersion") }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.ar:core:1.47.0")
}
