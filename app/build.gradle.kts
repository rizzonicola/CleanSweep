// build.gradle.kts (app)

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    id("kotlin-parcelize")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "com.cleansweep"
    compileSdk = 37
    compileSdkMinor = 1

    kotlin {
        jvmToolchain(17)
    }
    signingConfigs {
        // Release signing is optional: local builds and CI without secrets fall
        // back to the debug key instead of failing configuration.
        val releaseStoreFile = providers.gradleProperty("CLEANSWEEP_RELEASE_STORE_FILE")
            .orElse(providers.environmentVariable("ANDROID_KEYSTORE_PATH"))
        val releaseKeyAlias = providers.gradleProperty("CLEANSWEEP_RELEASE_KEY_ALIAS")
            .orElse(providers.environmentVariable("ANDROID_KEY_ALIAS"))
        if (releaseStoreFile.isPresent && releaseKeyAlias.isPresent) {
            create("release") {
                storeFile = file(releaseStoreFile.get())
                storePassword = providers.gradleProperty("CLEANSWEEP_RELEASE_STORE_PASSWORD")
                    .orElse(providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD")).orNull
                keyAlias = releaseKeyAlias.get()
                keyPassword = providers.gradleProperty("CLEANSWEEP_RELEASE_KEY_PASSWORD")
                    .orElse(providers.environmentVariable("ANDROID_KEY_PASSWORD")).orNull
            }
        }
    }

    defaultConfig {
        applicationId = "com.cleansweep"
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        versionName = "1.0.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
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
        resources {
            resources.excludes.add("META-INF/AL2.0")
            resources.excludes.add("META-INF/LGPL2.1")
            resources.excludes.add("META-INF/DEPENDENCIES")
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val appName = "cleansweep"
            val versionName = output.versionName.get()
            val buildType = variant.buildType

            (output as? com.android.build.api.variant.impl.VariantOutputImpl)?.outputFileName?.set(
                "$appName-v$versionName-$buildType.apk"
            )
        }
    }
}

// Minimal configuration for the AboutLibraries plugin.
// This enables the plugin to scan dependencies and generate license data.
aboutLibraries {

}

dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

    // Core Android dependencies
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.core.splashscreen)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Hilt integration for WorkManager
    implementation(libs.androidx.hilt.work)

    // Compose
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    debugImplementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material3.window.size)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Room
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.room.ktx)

    // Coil 3 (no network module: the app is offline-only)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.coil.gif)

    // ExoPlayer (Media3)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    // DataStore for preferences
    implementation(libs.androidx.datastore.preferences)

    // DocumentFile for folder/file operations
    implementation(libs.androidx.documentfile)

    // Licenses
    implementation(libs.aboutlibraries.compose.m3)

    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit.ktx)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
