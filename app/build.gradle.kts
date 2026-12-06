import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// versionCode = number of commits, so every build from a newer commit installs over the old one.
val commitCount: Int = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
    .standardOutput.asText.map { it.trim().toInt() }.getOrElse(1)

android {
    namespace = "dev.santi.bed"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.santi.bed"
        minSdk = 31
        targetSdk = 36
        versionCode = commitCount
        versionName = "0.1.$commitCount"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testBuildType = "debug"
    }

    // One debug keystore kept in the repo so every build is signed the same way and
    // updates install over the previous version (no "signature mismatch").
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
    }
    // real = the bed over Bluetooth; sim = a simulated bed inside the app, for testing on the phone without
    // moving the real bed. Different package id, so both install side by side.
    flavorDimensions += "bed"
    productFlavors {
        create("real") { dimension = "bed" }
        create("sim") {
            dimension = "bed"
            applicationIdSuffix = ".sim"
            versionNameSuffix = "-sim"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Test helpers used by both the Robolectric tests and the on-phone suite (spec 011: one "cut label" check).
    sourceSets {
        getByName("test").java.srcDir("src/sharedTest/java")
        getByName("androidTestSim").java.srcDir("src/sharedTest/java")
    }
    testOptions { unitTests.isIncludeAndroidResources = true } // Robolectric UI tests need resources
    lint {
        abortOnError = true
        warningsAsErrors = true // a new lint warning fails checks/standard
        checkReleaseBuilds = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

// The phone-suite APK gets the app's versionName too (src/androidTestSim/AndroidManifest.xml): checks/publish compares it.
androidComponents {
    onVariants { it.androidTest?.manifestPlaceholders?.put("bedVersion", "0.1.$commitCount") }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // On-device suite (src/androidTestSim): runs on the A06 against the simulated bed only.
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(kotlin("test-junit"))
}

// Robolectric downloads its android-all jar inside the test JVM: hand it the sandbox proxy, if any.
tasks.withType<Test>().configureEach {
    System.getProperty("https.proxyHost")?.let { host ->
        val port = System.getProperty("https.proxyPort") ?: "3128"
        systemProperty("robolectric.dependency.proxy.host", host)
        systemProperty("robolectric.dependency.proxy.port", port)
        systemProperty("https.proxyHost", host)
        systemProperty("https.proxyPort", port)
    }
}
