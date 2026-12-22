import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val marketingVersion: String = Regex("""MARKETING_VERSION:\s*"([^"]+)"""")
    .find(rootProject.file("../ios/project.yml").readText())?.groupValues?.get(1)
    ?: error("MARKETING_VERSION not found in apps/ios/project.yml")

val keystorePath: String? = System.getenv("ROARLY_ANDROID_KEYSTORE")

val generatedAssetsDir = layout.buildDirectory.dir("generated/roarlyAssets")
val syncRoarlySounds by tasks.registering(Sync::class) {
    into(generatedAssetsDir)
    into("Sounds") {
        from(rootProject.file("../ios/App/Resources/Sounds"))
    }
}

android {
    namespace = "com.hejitech.roarly.wear"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.hejitech.roarly"
        minSdk = 30 // Wear OS 3+
        targetSdk = 36
        // Phone and watch share one Play listing (same package), so their version codes must differ.
        versionCode = (findProperty("versionCode") as String?)?.toInt()?.plus(1) ?: 2
        versionName = marketingVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(syncRoarlySounds)
        }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ROARLY_ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ROARLY_ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ROARLY_ANDROID_KEY_PASSWORD") ?: System.getenv("ROARLY_ANDROID_KEYSTORE_PASSWORD")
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

    androidResources {
        noCompress += listOf("m4a")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.matching { it.name.contains("Assets") || it.name == "preBuild" }.configureEach {
    dependsOn(syncRoarlySounds)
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

    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
