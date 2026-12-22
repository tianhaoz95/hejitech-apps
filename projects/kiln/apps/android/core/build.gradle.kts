// Pure Kotlin (no Android): the protocols and rules Kiln is made of, unit-tested on the JVM.
//   acp/       Agent Client Protocol client (the app ⇄ dsh over the node process's stdio)
//   mcp/       MCP server protocol (dsh ⇄ the phone's tools over Streamable HTTP)
//   caps/      the capability catalog, plugin manifests and the policy deciding allow / ask / deny
//   plugins/   the plugin store: versions, current version, rollback
//   timeline/  folds ACP updates into the conversation the agent shell draws
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
