import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Semantic version. Release builds get it from the git tag (vMAJOR.MINOR.PATCH) via
// -PappVersion=1.2.3; local builds default to a "-dev" version.
val appVersion = (findProperty("appVersion") as String?) ?: "1.0.0-dev"
val (vMajor, vMinor, vPatch) = appVersion.substringBefore('-').split('.').map { it.toInt() }

// Release signing: from environment variables (CI) or, locally, from a properties file kept
// outside the repo. Without either, release builds fall back to the debug key.
val signing: Map<String, String>? = run {
    System.getenv("SIGNING_KEYSTORE")?.let { ks ->
        return@run mapOf(
            "keystore" to ks,
            "alias" to System.getenv("SIGNING_KEY_ALIAS"),
            "storePassword" to System.getenv("SIGNING_STORE_PASSWORD"),
            "keyPassword" to System.getenv("SIGNING_KEY_PASSWORD"),
        )
    }
    val file = File(System.getProperty("user.home"), ".android/standby-release/signing.properties")
    if (!file.exists()) return@run null
    Properties().apply { file.inputStream().use(::load) }.let { p -> p.stringPropertyNames().associateWith { p.getProperty(it) } }
}

android {
    namespace = "app.standbyclock"
    // Compose 1.13 needs the 37.1+ platform; AGP downloads it if missing.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "app.standbyclock"
        minSdk = 31
        targetSdk = 37
        // 1.2.3 -> 10203, so every release installs over the previous one.
        versionCode = vMajor * 10_000 + vMinor * 100 + vPatch
        versionName = appVersion
    }

    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = file(signing.getValue("keystore"))
                keyAlias = signing.getValue("alias")
                storePassword = signing.getValue("storePassword")
                keyPassword = signing.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // Shrunk exactly like a release, but installs next to it (".qa") with the debug key:
        // for checking R8 didn't break anything before publishing.
        create("qa") {
            initWith(getByName("release"))
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-qa"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.window)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
}
