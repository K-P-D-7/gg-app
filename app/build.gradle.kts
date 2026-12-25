plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.kishan.together"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kishan.together"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "1.9.0"
    }

    // Release signing is supplied only through a private, durable signing key.
    val codexKeyPath = System.getenv("CODEX_KEYSTORE_PATH")
    val codexKeyPassword = System.getenv("CODEX_KEYSTORE_PASSWORD")
    if (!codexKeyPath.isNullOrBlank() && !codexKeyPassword.isNullOrBlank()) {
        signingConfigs {
            create("codex") {
                storeFile = file(codexKeyPath)
                storeType = "PKCS12"
                storePassword = codexKeyPassword
                keyAlias = "codex"
                keyPassword = codexKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        buildTypes {
            getByName("release") {
                signingConfig = signingConfigs.getByName("codex")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    // ActivityResult requires Fragment 1.3+; resolve older transitive versions.
    implementation("androidx.fragment:fragment:1.7.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-database")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    testImplementation("junit:junit:4.13.2")
}
