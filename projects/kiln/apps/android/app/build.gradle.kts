import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// One version for every Kiln surface, bumped by scripts/cut_release.sh kiln.
val kilnVersion: String = Regex(""""version"\s*:\s*"([^"]+)"""")
    .find(rootProject.file("../../package.json").readText())?.groupValues?.get(1)
    ?: error("version not found in projects/kiln/package.json")

// One codebase, two editions (decision #98). `os`: Origami's own image (phase 2, signed with the
// platform key there) and sideloaded APKs: the privileged permissions are requested and granted
// only on the image. `play`: the Play Store app, without them, its models in asset packs. The code
// is the same: features follow what the phone allows at run time (core/…/platform/Powers).
android {
    namespace = "com.hejitech.kiln"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.hejitech.kiln"
        minSdk = 30
        targetSdk = 36
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = kilnVersion
        // Termux's Node build is aarch64 only.
        ndk { abiFilters += "arm64-v8a" }
    }

    flavorDimensions += "edition"
    productFlavors {
        create("os") { dimension = "edition"; buildConfigField("String", "EDITION", "\"os\"") }
        create("play") { dimension = "edition"; buildConfigField("String", "EDITION", "\"play\"") }
    }
    // Only the Play bundle uses them: the os APK carries the models as jniLibs, a play APK (for
    // testing) has none (bundletool --local-testing serves the packs).
    assetPacks += listOf(":phonemodel", ":voicemodels")

    // The Play upload key (~/Credentials/kiln/android-upload.env, GitHub secrets in CI) when it's set;
    // otherwise release builds are signed with the debug key, for sideloading.
    val uploadKey = System.getenv("KILN_ANDROID_KEYSTORE")?.takeIf { it.isNotBlank() && file(it).exists() }
    signingConfigs {
        if (uploadKey != null) create("upload") {
            storeFile = file(uploadKey)
            storePassword = System.getenv("KILN_ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KILN_ANDROID_KEY_ALIAS") ?: "upload"
            keyPassword = System.getenv("KILN_ANDROID_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (uploadKey != null) "upload" else "debug")
        }
    }

    // libnode.so is an executable: it must be extracted to nativeLibraryDir (the only place an app
    // may execute code from), so native libraries are stored the legacy, extracted way.
    // The on-phone model (libkilnmodel.so, a GGUF file, not ELF) rides along the same way so the
    // model server can open it in place; there is nothing in it to strip.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/libonnxruntime.so"
            keepDebugSymbols += "**/libkilnmodel.so"
            // The speech model's files (libkilnstt-*.so, ONNX Runtime models, not ELF) likewise.
            keepDebugSymbols += "**/libkilnstt-*.so"
            // The system image (phase 2) installs the model next to the APK; a presigned APK
            // can't be stripped afterwards, so `-PkilnSystem` builds it without the model inside.
            if (project.hasProperty("kilnSystem")) excludes += listOf("**/libkilnmodel.so", "**/libkilnstt-*.so")
        }
    }

    // runtime.zip is already compressed; don't spend time deflating it again.
    androidResources { noCompress += "zip" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The Play edition's models come in asset packs (:phonemodel, :voicemodels), not inside the app.
androidComponents {
    onVariants(selector().withFlavor("edition" to "play")) { v ->
        v.packaging.jniLibs.excludes.addAll(listOf("**/libkilnmodel.so", "**/libkilnstt-*.so", "**/libkilntts-*.so"))
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// The agent runtime (runtime/scripts/build_runtime.sh) must exist before packaging.
val checkRuntime by tasks.registering {
    doLast {
        val zip = file("src/main/assets/runtime.zip")
        val node = file("src/main/jniLibs/arm64-v8a/libnode.so")
        if (!zip.exists() || !node.exists()) {
            throw GradleException("The agent runtime is missing: run projects/kiln/runtime/scripts/build_runtime.sh first")
        }
    }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(checkRuntime) }

dependencies {
    implementation(project(":core"))
    implementation(libs.core.ktx)
    implementation(libs.webkit)
    implementation(libs.credentials)
    implementation(libs.lifecycle.runtime.ktx)
    // Installs the baseline profile (src/main/baseline-prof.txt + the libraries' own) on Play installs (#145).
    implementation(libs.profileinstaller)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    // On-phone speech to text (Moonshine v2 streaming, MIT): only its Transcriber, fed by Kiln's own
    // microphone loop with the bundled model (voice-model.lock); its downloader and UI aren't used.
    implementation(libs.moonshine.voice) {
        exclude(group = "com.squareup.okhttp3")
        exclude(group = "androidx.work")
        exclude(group = "com.google.android.material")
    }
    // "Hey Ori" (decision #44): the wake word's three small ONNX models. Same version as the ONNX
    // Runtime inside Moonshine's library, so the two share one libonnxruntime.so (pickFirsts).
    implementation(libs.onnxruntime.android)
    // The Play edition's models (decision #98): Play Asset Delivery.
    "playImplementation"(libs.play.asset.delivery)
    testImplementation(libs.junit)
}
