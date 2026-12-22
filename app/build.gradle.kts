import java.security.KeyStore
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val permanentSigningStore = providers.environmentVariable("LACREME_SIGNING_STORE").orNull

val localPreview = providers.gradleProperty("helenaPreview").orNull == "true"
// Explicit handoff variant: official identity, non-debuggable, no signing key in CI.
val unsignedPreview = providers.gradleProperty("helenaUnsignedPreview").orNull == "true"
if (unsignedPreview) {
    require(localPreview) { "helenaUnsignedPreview exige helenaPreview=true." }
    val signingVariables = listOf("LACREME_SIGNING_STORE", "LACREME_SIGNING_ALIAS",
        "LACREME_SIGNING_STORE_PASSWORD", "LACREME_SIGNING_KEY_PASSWORD")
    require(signingVariables.none { providers.environmentVariable(it).isPresent }) {
        "A compilação sem assinatura não aceita variáveis de assinatura."
    }
    require(!providers.gradleProperty("helenaDebugKeystore").isPresent) {
        "A compilação sem assinatura não aceita keystore de debug."
    }
}

android {
    namespace = "br.com.helena"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.com.helena.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = if (localPreview) 60 else 23
        versionName = if (localPreview) "0.8.7" else "0.6.5"
        buildConfigField("boolean", "LOCAL_MODELS", localPreview.toString())
        manifestPlaceholders["helenaAppName"] = "laCreme"
    }

    if (localPreview) {
        sourceSets.getByName("debug").jniLibs.srcDir("src/localPreview/jniLibs")
        buildTypes.getByName("debug") {
            applicationIdSuffix = if (permanentSigningStore == null && !unsignedPreview) ".preview.dev" else ".preview"
            manifestPlaceholders["helenaAppName"] = if (permanentSigningStore == null && !unsignedPreview) "laCreme Dev" else "laCreme"
            if (unsignedPreview) {
                isDebuggable = false
                signingConfig = null
            }
        }
    }

    providers.gradleProperty("helenaDebugKeystore").orNull?.let { path ->
        signingConfigs.getByName("debug").storeFile = file(path)
    }

    val signingStore = permanentSigningStore
    if (signingStore != null) {
        val signingAlias = providers.environmentVariable("LACREME_SIGNING_ALIAS").orNull
        val signingStorePassword = providers.environmentVariable("LACREME_SIGNING_STORE_PASSWORD").orNull
        val signingKeyPassword = providers.environmentVariable("LACREME_SIGNING_KEY_PASSWORD").orNull
        require(!signingAlias.isNullOrBlank() && !signingStorePassword.isNullOrBlank() && !signingKeyPassword.isNullOrBlank()) {
            "Configure as quatro variáveis de assinatura da laCreme."
        }
        if (localPreview) {
            val store = KeyStore.getInstance(file(signingStore), signingStorePassword.toCharArray())
            require(store.isKeyEntry(signingAlias)) { "A chave privada da laCreme Teste está ausente." }
            val certificate = requireNotNull(store.getCertificate(signingAlias))
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
                .joinToString("") { "%02x".format(it) }
            require(fingerprint == "e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb") {
                "O certificado informado não corresponde à assinatura definitiva da laCreme Teste."
            }
            buildTypes.getByName("debug").isDebuggable = false
        }
        signingConfigs.getByName("debug") {
            storeFile = file(signingStore)
            storePassword = signingStorePassword
            keyAlias = signingAlias
            keyPassword = signingKeyPassword
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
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
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.24.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
}
