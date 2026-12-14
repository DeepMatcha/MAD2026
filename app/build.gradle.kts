
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val configuredSchoolBroker = providers.gradleProperty("MAD_SCHOOL_OAUTH_BASE_URL")
    .orElse(providers.environmentVariable("MAD_SCHOOL_OAUTH_BASE_URL")).orNull.orEmpty().trim()
val schoolBrokerBaseUrl = if (configuredSchoolBroker.isEmpty()) "" else {
    val uri = URI(configuredSchoolBroker)
    require(uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null &&
        uri.port in -1..65535 && uri.port != 0 && uri.rawPath.trim('/').split('/').all {
            it.matches(Regex("[A-Za-z0-9._~-]*")) && it != "." && it != ".."
        } && !uri.rawPath.contains("//") &&
        uri.rawQuery == null && uri.rawFragment == null) { "MAD_SCHOOL_OAUTH_BASE_URL must be an HTTPS base URL" }
    "https://" + uri.host.lowercase() + (if (uri.port in setOf(-1, 443)) "" else ":" + uri.port) + uri.rawPath.trimEnd('/')
}

android {
    namespace = "org.deepmatcha.mad"
    compileSdk = 36

    defaultConfig {
        buildConfigField("String", "SCHOOL_OAUTH_BASE_URL", "\"$schoolBrokerBaseUrl\"")
        minSdk = 26
        applicationId = "org.deepmatcha.mad"
        targetSdk = 36
        versionCode = 10
        versionName = "0.1.9"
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

dependencies {
    // Existing team modules
    implementation(project(":on-device-litert"))
    implementation(libs.androidx.activity)
    implementation(libs.kotlinx.coroutines.android)
    implementation(project(":contract"))
    implementation(project(":backend"))
    implementation(project(":demo-data"))
    implementation("androidx.compose.material:material-icons-extended")
    // Compose BOM
    implementation(platform(libs.androidx.compose.bom))

    // Jetpack Compose
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.markwon.core)
    implementation(libs.markwon.tables)
    // Compose Preview
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
