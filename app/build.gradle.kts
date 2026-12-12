plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}
android {
    namespace = "com.resq.emergency"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.resq.emergency"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // The API handles credentials and bearer tokens, so require TLS for every build.
        val baseUrl = providers.gradleProperty("resqBaseUrl").orNull
            ?: error("Set -PresqBaseUrl to an HTTPS API base URL ending in '/'.")
        require(baseUrl.startsWith("https://", ignoreCase = true)) {
            "resqBaseUrl must use HTTPS."
        }
        require(baseUrl.endsWith("/")) { "resqBaseUrl must end in '/'." }
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
        // Set -PresqMapStyleUrl= (empty) to disable the map, or point to another provider.
        val mapStyle = providers.gradleProperty("resqMapStyleUrl")
            .getOrElse("https://tiles.openfreemap.org/styles/liberty")
        buildConfigField("String", "MAP_STYLE_URL", "\"$mapStyle\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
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
}
