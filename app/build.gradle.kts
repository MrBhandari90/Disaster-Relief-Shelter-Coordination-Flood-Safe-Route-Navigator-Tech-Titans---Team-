plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}
android {
    namespace = "com.resq.emergency"
    compileSdk = 35
    ndkVersion = "26.1.10909125"
    defaultConfig {
        applicationId = "com.resq.emergency"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Release builds require HTTPS; debug builds may use plain HTTP for local development.
        val baseUrl = providers.gradleProperty("resqBaseUrl").orNull
            ?: error("Set -PresqBaseUrl to an API base URL ending in '/'.")
        val isHttps = baseUrl.startsWith("https://", ignoreCase = true)
        val isHttp = baseUrl.startsWith("http://", ignoreCase = true)
        require(isHttps || isHttp) {
            "resqBaseUrl must start with http:// or https://."
        }
        require(baseUrl.endsWith("/")) { "resqBaseUrl must end in '/'." }
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
        tasks.configureEach {
            if (name.contains("Release")) {
                doFirst {
                    require(isHttps) { "Release builds require an HTTPS resqBaseUrl." }
                }
            }
        }
        // Set -PresqMapStyleUrl= (empty) to disable the map, or point to another provider.
        val mapStyle = providers.gradleProperty("resqMapStyleUrl")
            .getOrElse("https://tiles.openfreemap.org/styles/liberty")
        buildConfigField("String", "MAP_STYLE_URL", "\"$mapStyle\"")
        // Set true only when the style's tile host (self-hosted or licensed) permits offline download.
        val offlineMaps = providers.gradleProperty("resqOfflineMaps").getOrElse("false") == "true"
        buildConfigField("boolean", "OFFLINE_MAPS", "$offlineMaps")
        ndk { abiFilters += "arm64-v8a" }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    androidResources { noCompress += "gguf" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}
// Never produce an APK without the real model.
tasks.named("preBuild") {
    doFirst {
        check(file("src/main/assets/models/qwen2.5-0.5b-instruct-q4_k_m.gguf").length() > 100_000_000L) {
            "Model missing: run python scripts/fetch_ai.py"
        }
    }
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.datastore)
    implementation(libs.maplibre)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
}
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
