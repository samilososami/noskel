import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keys = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "app.noskel"
    compileSdk = 36
    ndkVersion = "28.1.13356709"
    defaultConfig {
        applicationId = "app.noskel"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
        // Phones are 64-bit ARM. Pass -Pemulator to also build for an x86_64 emulator.
        ndk { abiFilters += if (hasProperty("emulator")) listOf("x86_64") else listOf("arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release")
                // Nothing links to the CPU libraries, they are loaded by path: without naming them they stay out of the APK.
                targets += "noskel"
                targets += (if (hasProperty("emulator")) listOf("x64", "haswell")
                else listOf("8.0_1", "8.2_1", "8.2_2", "8.6_1", "9.0_1", "9.2_1", "9.2_2").map { "android_armv$it" }).map { "ggml-cpu-$it" }
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    signingConfigs {
        create("release") {
            if (keys.isNotEmpty()) {
                storeFile = rootProject.file(keys.getProperty("file"))
                storePassword = keys.getProperty("password")
                keyAlias = keys.getProperty("alias")
                keyPassword = keys.getProperty("password")
            }
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keys.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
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
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // The engine picks the CPU library that matches the phone by listing this folder, so it has to exist on disk.
        jniLibs.useLegacyPackaging = true
    }
    testOptions.unitTests.isReturnDefaultValues = true
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
