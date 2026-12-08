plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "br.com.helena"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.com.helena.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "0.5.8"
        manifestPlaceholders["helenaAppName"] = "laCreme"
    }

    if (providers.gradleProperty("helenaPreview").orNull == "true") {
        buildTypes.getByName("debug") {
            applicationIdSuffix = ".preview"
            manifestPlaceholders["helenaAppName"] = "laCreme Teste"
        }
    }

    providers.gradleProperty("helenaDebugKeystore").orNull?.let { path ->
        signingConfigs.getByName("debug").storeFile = file(path)
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("org.commonmark:commonmark:0.24.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.browser:browser:1.8.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
}
