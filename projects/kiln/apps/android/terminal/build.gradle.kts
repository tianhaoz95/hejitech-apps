import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Origami Terminal: the agent's Linux terminal, a separate app so commands run as their own Linux
// user, with none of Origami's permissions (texts, contacts, calls, camera) and no access to
// Origami's files (decision #30). It targets Android 9 (API 28), like Termux, so programs the agent
// installs (Alpine's apk) can run from its data folder; it is sideloaded, never on a store.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val kilnVersion: String = Regex(""""version"\s*:\s*"([^"]+)"""")
    .find(rootProject.file("../../package.json").readText())?.groupValues?.get(1)
    ?: error("version not found in projects/kiln/package.json")

android {
    namespace = "com.hejitech.kiln.terminal"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.hejitech.kiln.terminal"
        minSdk = 30
        @Suppress("ExpiredTargetSdkVersion")
        targetSdk = 28
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = kilnVersion
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Same key as Origami: the terminal answers only to apps signed like it.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // The pty calls (src/main/cpp, decision #148).
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    // proot and its loader are executables: extracted to nativeLibraryDir like Origami's node.
    packaging { jniLibs { useLegacyPackaging = true } }
    lint { disable += "ExpiredTargetSdkVersion" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

val checkTerminal by tasks.registering {
    doLast {
        if (!file("src/main/assets/alpine.tar.gz").exists() || !file("src/main/jniLibs/arm64-v8a/libproot.so").exists()) {
            throw GradleException("The terminal's Linux is missing: run projects/kiln/runtime/scripts/build_terminal.sh first")
        }
    }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(checkTerminal) }

dependencies {
    implementation(project(":core"))
}
