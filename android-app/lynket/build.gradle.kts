/*
 *  Lynket
 *
 *  Copyright (C) 2025 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinParcelize)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.room3)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "arun.com.chromer"
    compileSdk = 37

    defaultConfig {
        applicationId = "arun.com.chromer"
        minSdk = 24 // Android 7.0+ (Decision: Bump from 23)
        targetSdk = 36 // Set explicitly: AGP 9 defaults targetSdk to compileSdk
        versionCode = 56
        versionName = "2.1.3"

        testInstrumentationRunner = "arun.com.chromer.HiltTestRunner" // Phase 1.1: Hilt test runner
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        resValues = true // AGP 9 turns resValue off by default; every build type sets app_name
        compose = true
    }

    buildTypes {
        release {
            resValue("string", "app_name", "Lynket")
            // The home screen shortcuts open the build they belong to (res/xml/shortcuts.xml).
            resValue("string", "shortcut_package", defaultConfig.applicationId!!)
            isDebuggable = false
            // R8 code and resource shrinking. AGP adds proguard-android-optimize.txt (includeDefault) and
            // the app rules in src/main/keepRules/*.keep, which also reach the benchmark build type.
            optimization {
                enable = true
                keepRules {
                    includeDefault = true
                }
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = " - dev"
            resValue("string", "app_name", "Lynket Dev")
            resValue("string", "shortcut_package", defaultConfig.applicationId!! + ".debug")
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = true
        }
        // Release-like build used only by the :benchmark module to measure start-up and frame times.
        create("benchmark") {
            // initWith copies release's optimization block: R8 and resource shrinking with the same rules.
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".benchmark"
            resValue("string", "app_name", "Lynket-bench")
            resValue("string", "shortcut_package", defaultConfig.applicationId!! + ".benchmark")
            isDebuggable = false
            isProfileable = true
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/licenses/**"
            )
        }
    }

    lint {
        // Issues already in the code are listed in lint-baseline.xml; any new error fails the build.
        // Accept the current issues again with ./gradlew :lynket:updateLintBaseline.
        baseline = file("lint-baseline.xml")
        abortOnError = true
        disable += "MissingTranslation"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // PaperDB's Kryo setup reflects into java.util, which JDK 17+ closes to the
                // classpath; Android has no module system, so this is needed on the JVM only.
                it.jvmArgs("--add-opens", "java.base/java.util=ALL-UNNAMED")
                // Robolectric's API 36 sandbox sets up shared memory through these JDK internals.
                it.jvmArgs("--add-exports", "java.base/jdk.internal.access=ALL-UNNAMED")
                it.jvmArgs("--add-opens", "java.base/java.io=ALL-UNNAMED")
                // One test JVM holds a Robolectric sandbox per configuration (themes, qualifiers,
                // native graphics); the default 512 MB heap ran out once the dialog tests joined.
                it.maxHeapSize = "3g"
            }
        }
    }
}

dependencies {
    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Compose BOM
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // Hilt Dependency Injection - Phase 1.1: Enabled
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    // Hilt Testing
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    androidTestImplementation(libs.hilt.android.testing)
    // HiltTestRunner extends AndroidJUnitRunner, which comes from androidx.test:runner
    androidTestImplementation(libs.androidx.test.runner)
    // The emulator bubble tests run with the AndroidJUnit4 runner of the AndroidX JUnit extension
    androidTestImplementation(libs.androidx.junit)
    // InstrumentationRegistry and the app context the emulator bubble tests post from
    androidTestImplementation(libs.androidx.test.core)
    // Assertions of the emulator bubble tests, the same library as the unit tests
    androidTestImplementation(libs.truth)
    // Generates the Hilt test components that inject the real bubble classes into the emulator tests
    kspAndroidTest(libs.hilt.compiler)

    // Coroutines
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    // Phase 8: RxJava interop removed - migration complete

    // Room 3 (history database)
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.room3.paging)
    ksp(libs.androidx.room3.compiler)

    // DataStore
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore.core)
    // One-time read of the per-app rules that release 2.1.3 saved with PaperDB
    implementation(libs.paperdb)

    // HTML parsing for the reader and website details (util/parser/extraction)
    implementation(libs.jsoup)

    // Paging 3
    implementation(libs.androidx.paging.common)
    implementation(libs.androidx.paging.compose)

    // Image loading - Coil 3 (Compose images, favicons and app icons)
    implementation(libs.coil)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Logging
    implementation(libs.timber)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.mockk)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.lifecycle.viewmodel.testing)
    testImplementation(libs.androidx.paging.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)

    // Pull to refresh around the web view, and website and app colours
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.palette)

    // Disk LRU cache module
    implementation(project(":disk-cache"))

    // Installs the shipped Baseline Profile on devices without Play's cloud profiles
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// One profile in src/main/generated/baselineProfiles, shipped by every non-debug build
// (benchmark and release). Generate it with ./gradlew :lynket:generateBaselineProfile.
baselineProfile {
    mergeIntoMain = true
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

// Compose compiler stability reports, only on request:
// ./gradlew :lynket:assembleRelease -Plynket.composeReports=true writes build/compose_compiler/.
if (providers.gradleProperty("lynket.composeReports").orNull == "true") {
    composeCompiler {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }
}

kotlin {
    compilerOptions {
        // jvmTarget follows android.compileOptions.targetCompatibility (17) with built-in Kotlin.
        freeCompilerArgs.addAll(
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api"
        )
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-path")
}

// Resolved versions are pinned in gradle.lockfile; refresh with --write-locks after a dependency change.
dependencyLocking {
    lockAllConfigurations()
}

// The app stays Compose-only on KSP alone: `check` runs scripts/check-compose-only.sh (it needs
// bash, as shipped with Git for Windows), so a layout, a View screen, a Fragment, an adapter or an
// old annotation processor plugin that comes back fails the build check. Run it alone with
// ./gradlew :lynket:checkComposeOnly.
val checkComposeOnly by tasks.registering(Exec::class) {
    group = "verification"
    description = "Fails when a layout, a View screen, a Fragment, an adapter or the old annotation processor plugin comes back."
    workingDir = rootDir
    commandLine("bash", "scripts/check-compose-only.sh")
}

tasks.named("check") {
    dependsOn(checkComposeOnly)
}
