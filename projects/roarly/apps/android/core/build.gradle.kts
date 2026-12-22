import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}

val generatedLexiconsDir = layout.buildDirectory.dir("generated/roarlyLexicons")
val syncLexicons by tasks.registering(Sync::class) {
    into(generatedLexiconsDir)
    into("Lexicons") {
        from(rootProject.file("../ios/RoarlyKit/Sources/RoarlyKit/Lexicons"))
    }
}

val generatedTestResourcesDir = layout.buildDirectory.dir("generated/roarlyTestResources")
val syncTestResources by tasks.registering(Sync::class) {
    from(rootProject.file("../ios/RoarlyKit/Tests/RoarlyKitTests/Resources"))
    into(generatedTestResourcesDir)
}

android {
    namespace = "com.hejitech.roarly.core"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    sourceSets {
        getByName("main") {
            resources.srcDir(syncLexicons)
        }
        getByName("test") {
            resources.srcDir(syncTestResources)
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.matching { it.name.contains("JavaRes") || it.name == "preBuild" }.configureEach {
    dependsOn(syncLexicons, syncTestResources)
}

tasks.withType<Test>().configureEach {
    dependsOn(syncLexicons, syncTestResources)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
