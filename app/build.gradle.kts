plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

android {
    namespace = "app.overset"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.overset"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }
    // Your own key, named in ~/.gradle/gradle.properties so it never enters the repository. See CONTRIBUTING.md.
    val key = findProperty("overset.key.file") as String?
    if (key != null) signingConfigs.create("release") {
        storeFile = file(key)
        storePassword = findProperty("overset.key.storePassword") as String?
        keyAlias = findProperty("overset.key.alias") as String?
        keyPassword = findProperty("overset.key.password") as String?
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without a key of your own the build is signed with your debug key, so it still installs.
            signingConfig = signingConfigs.getByName(if (key != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The one native library comes already stripped, and stripping it again only prints a warning.
    packaging { jniLibs { keepDebugSymbols += "**/*.so" } }
    buildFeatures { compose = true }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "3g"
            // A folder of real app files for the screen tour. Without it, only the self-contained tests run.
            it.systemProperty("tour.apps", System.getProperty("tour.apps") ?: "")
            it.systemProperty("tour.out", System.getProperty("tour.out") ?: "")
            it.testLogging { showStandardStreams = true }
        }
    }
    lint {
        warningsAsErrors = true
        abortOnError = true
        // Versions are pinned on purpose, and the app list is what this app is for.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "QueryAllPackagesPermission")
    }
}

kotlin { compilerOptions { allWarningsAsErrors = true; jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
