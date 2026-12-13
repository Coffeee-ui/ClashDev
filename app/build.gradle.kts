import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.clashdev.game"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "dev.clashdev.game"
        minSdk = 29
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val otaPublicKeyB64 = (project.findProperty("OTA_PUBLIC_KEY_B64") as String?)
            ?: "Tj0rS+VWKDKz83Zp97ZkdGCFY2PO49iuEg4wIagBvA8="
        val otaManifestUrl = (project.findProperty("OTA_MANIFEST_URL") as String?)
            ?: "https://raw.githubusercontent.com/clashdev-game/clashdev-cloud/main/manifest.json"
        buildConfigField("String", "OTA_PUBLIC_KEY_B64", "\"$otaPublicKeyB64\"")
        buildConfigField("String", "OTA_MANIFEST_URL", "\"$otaManifestUrl\"")
        buildConfigField("int", "SUPPORTED_SCHEMA_VERSION", "1")
        buildConfigField("int", "SUPPORTED_ENGINE_VERSION", "1")

        externalNativeBuild {
            cmake {
                arguments += listOf("-DCLASHDEV_BUILD_SHARED=ON")
            }
        }
    }

    buildTypes {
        debug {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            ndk {
                //noinspection ChromeOsAbiSupport
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
        }
        create("play") {
            dimension = "distribution"
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../core/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        disable += listOf("GradleDependency", "AndroidGradlePluginVersion")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.08.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-process:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.google.crypto.tink:tink-android:1.15.0")

    testImplementation("org.junit.jupiter:junit-jupiter-api:5.14.5")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.14.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.5")

    androidTestImplementation(platform("androidx.compose:compose-bom:2026.08.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation(platform("androidx.compose:compose-bom:2026.08.00"))
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
