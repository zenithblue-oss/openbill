plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

// Ktor's OkHttp engine pulls OkHttp 5.5, which needs compileSdk 37 (AGP 8.13 supports 36): stay on 5.3,
// which builds against 36. Every Android module needs it, not just the app, or the library AAR check fails.
subprojects {
    listOf("com.android.application", "com.android.library").forEach { id ->
        pluginManager.withPlugin(id) {
            configurations.configureEach {
                resolutionStrategy.eachDependency {
                    if (requested.group == "com.squareup.okhttp3" && requested.name.startsWith("okhttp")) useVersion("5.3.2")
                }
            }
        }
    }
}
