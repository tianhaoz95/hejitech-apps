import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val folioVersion: String = Regex(""""version":\s*"([^"]+)"""")
    .find(rootProject.file("../../services/web/package.json").readText())?.groupValues?.get(1)
    ?: error("version not found in services/web/package.json")

val keystorePath: String? = System.getenv("FOLIO_ANDROID_KEYSTORE")

android {
    namespace = "com.hejitech.folio.wear"
    compileSdk = 36

    defaultConfig {
        // Same package as the phone app: one Play listing (Wear OS form factor) and Wearable
        // Data Layer only connects apps with the same package and signing key.
        applicationId = "com.hejitech.folio"
        minSdk = 30
        targetSdk = 36
        versionCode = (findProperty("versionCode") as String?)?.toInt()?.plus(1) ?: 1
        versionName = folioVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("FOLIO_ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FOLIO_ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("FOLIO_ANDROID_KEY_PASSWORD") ?: System.getenv("FOLIO_ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            if (project.hasProperty("minifyDebug")) {
                isMinifyEnabled = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.wear.compose.material)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.input)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.junit)
}
