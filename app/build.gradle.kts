plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.saathi"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.saathi"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        buildConfigField("String", "BACKEND_URL", "\"https://saathi-demo-api.vercel.app\"")
    }
    buildTypes {
        debug {
            providers.gradleProperty("saathiLocalApiPort").orNull?.let { value ->
                val port = value.toInt()
                require(port in 1..65535) { "saathiLocalApiPort must be a valid TCP port" }
                buildConfigField("String", "BACKEND_URL", "\"http://127.0.0.1:$port\"")
            }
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
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("io.github.webrtc-sdk:android:150.7871.09")
    implementation(project(":guide"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
}
