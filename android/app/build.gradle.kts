import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.silver.navigator"
    compileSdk = 35
    defaultConfig { applicationId = "ru.silver.navigator"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    buildFeatures { buildConfig = true }
    buildTypes {
        getByName("debug") {
            // 127.0.0.1 works with `adb reverse` on a physical phone. ApiService also tries emulator and LAN addresses.
            buildConfigField("String", "API_BASE_URL", "\"http://127.0.0.1:8000\"")
        }
        getByName("release") {
            buildConfigField("String", "API_BASE_URL", "\"https://api.example.com\"")
        }
    }

    // Java and Kotlin must emit bytecode for the same JVM level.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.4")
}
