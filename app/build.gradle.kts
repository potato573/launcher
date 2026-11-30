plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.potato573.aura"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.potato573.aura"
        minSdk = 26
        targetSdk = 35
        versionCode = 127
        versionName = "0.33.1-dev"
        resourceConfigurations += listOf("en", "in")
    }

    // One fixed signing key for every build, wherever it is made: Android only installs an update
    // over an installed AURA (keeping its home layout and settings) when the key is the same.
    signingConfigs {
        getByName("debug") {
            storeFile = file("aura-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key so the CI artifact can be installed for testing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
        textReport = true
        textOutput = file("stdout")
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // AURA deliberately uses only the Android framework: no AndroidX, no Compose.
    // This keeps cold start, APK size and memory low on entry-level devices.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Robolectric runs the real activities on the JVM in CI: lifecycle, views, gestures.
    testImplementation("org.robolectric:robolectric:4.14.1")
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = true
        showCauses = true
    }
}
