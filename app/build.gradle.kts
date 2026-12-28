// build.gradle.kts (app)

plugins {
    id("com.android.application")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
    id("kotlin-parcelize")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.mikepenz.aboutlibraries.plugin")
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
        versionCode = 2
        versionName = "1.0.0"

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

// Configure Kotlin compiler to output more warnings
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        // Enable reporting of unused code for optimization purposes
        freeCompilerArgs.add("-Xreport-unused-for-optimization")
        // Enable all Kotlin compiler lint warnings
        freeCompilerArgs.add("-Xlint:all")
    }
}



// Minimal configuration for the AboutLibraries plugin.
// This enables the plugin to scan dependencies and generate license data.
aboutLibraries {

}

dependencies {
    val composeBomVersion = "2026.12.00"
    implementation(platform("androidx.compose:compose-bom:$composeBomVersion"))
    androidTestImplementation(platform("androidx.compose:compose-bom:$composeBomVersion"))

    // Core Android dependencies
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-service:2.11.1")
    implementation("androidx.core:core-splashscreen:1.2.0")

    // WorkManager
    val work_version = "2.12.0"
    implementation("androidx.work:work-runtime-ktx:$work_version")

    // Hilt integration for WorkManager
    implementation("androidx.hilt:hilt-work:1.4.0")

    // Compose
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.compose.material3:material3-window-size-class")

    implementation("com.google.dagger:hilt-android:2.61")
    ksp("com.google.dagger:hilt-compiler:2.61")
    implementation("androidx.hilt:hilt-navigation-compose:1.4.0")

    // Room
    implementation("androidx.room:room-runtime:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")

    // Coil
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")

    // ExoPlayer (Media3)
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
    implementation("androidx.media3:media3-common:1.11.2")

    // Permissions handling
    implementation("com.google.accompanist:accompanist-permissions:0.37.3")

    // DataStore for preferences
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    // DocumentFile for folder/file operations
    implementation("androidx.documentfile:documentfile:1.1.0")

    // Licenses
    implementation("com.mikepenz:aboutlibraries-compose-m3:15.3.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
