plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.20"
}

android {
    namespace = "music.nox.android"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "music.nox.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-preview"
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev" }
        release {
            val keyPath = providers.environmentVariable("NOX_SIGNING_STORE").orNull
            if (keyPath != null) {
                signingConfig = signingConfigs.create("owner") {
                    storeFile = file(keyPath)
                    storePassword = providers.environmentVariable("NOX_SIGNING_PASSWORD").get()
                    keyAlias = "nox"
                    keyPassword = storePassword
                }
            }
        }
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-session:1.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("org.apache.commons:commons-csv:1.10.0")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
}
