import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// versionCode = number of commits, so every build from a newer commit installs over the old one.
val commitCount: Int = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
    .standardOutput.asText.map { it.trim().toInt() }.getOrElse(1)

// Signing values (spec 022); missing ones only fail tasks that sign an APK, with a message saying what to do.
class BedSigning(get: (String) -> String?) {
    val storeFile = get("bedSigningStoreFile") ?: "${System.getProperty("user.home")}/.config/bed/signing.keystore"
    val storePassword = get("bedSigningStorePassword")
    val keyAlias = get("bedSigningKeyAlias") ?: "bed"
    val keyPassword = get("bedSigningKeyPassword")
    val missing = buildList {
        if (!File(storeFile).isFile) add("keystore file $storeFile")
        if (storePassword.isNullOrEmpty()) add("bedSigningStorePassword")
        if (keyPassword.isNullOrEmpty()) add("bedSigningKeyPassword")
    }
    val ready = missing.isEmpty()
}
val signing = BedSigning { providers.gradleProperty(it).orNull }
// Only the tasks that sign an APK need the key: unit tests and lint still run without it.
tasks.withType<com.android.build.gradle.tasks.PackageAndroidArtifact>().configureEach {
    doFirst {
        if (!signing.ready) throw GradleException(
            "bed signing key missing: ${signing.missing.joinToString()}. Restore it from the backup or make a " +
                "new one: DETAILS.md \"Signing\" (a new key means one uninstall + reinstall on every phone)."
        )
    }
}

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

    // Signing key lives OUTSIDE the repo (spec 022): ~/.config/bed/signing.keystore, passwords in
    // ~/.gradle/gradle.properties (bedSigning*) or env ORG_GRADLE_PROJECT_bedSigning*. Same key every build, so
    // updates install over the previous version. How to restore or recreate it: DETAILS.md "Signing".
    signingConfigs {
        create("bed") {
            if (signing.ready) {
                storeFile = file(signing.storeFile)
                storePassword = signing.storePassword
                keyAlias = signing.keyAlias
                keyPassword = signing.keyPassword
            }
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("bed") }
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
