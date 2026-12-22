plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Private signing material comes only from CI secrets or local shell environment.
val releaseSigningKeys = listOf(
    "HG_RELEASE_STORE_FILE",
    "HG_RELEASE_STORE_PASSWORD",
    "HG_RELEASE_KEY_ALIAS",
    "HG_RELEASE_KEY_PASSWORD",
)
val releaseSigningValues = releaseSigningKeys.associateWith { System.getenv(it) }
val releaseSigningConfigured = releaseSigningKeys.all {
    !releaseSigningValues[it].isNullOrBlank()
}

// Identify the checked-out app source and the actual SDK build stamp separately.
// The daily updater may pin a new SDK without changing the checkout commit.
val appCheckoutSha = runCatching {
    providers.exec {
        workingDir(rootProject.projectDir)
        commandLine("git", "rev-parse", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { it.matches(Regex("[a-f0-9]{40}")) } ?: "unknown"
val sdkBuildScript = rootProject.file("scripts/build-openhongguo-16kb.sh").readText()
val expectedSdkStamp = Regex("""(?m)^PATCH_ID="([a-zA-Z0-9_-]+)"$""")
    .find(sdkBuildScript)?.groupValues?.get(1) ?: "unknown"
val expectedSdkSha = Regex("""(?m)^SOURCE_SHA="([a-f0-9]{40})"$""")
    .find(sdkBuildScript)?.groupValues?.get(1) ?: "unknown"
val sdkStampFile = file("libs/openhongguo-16kb-recovery.aar.buildstamp")
val actualSdkStamp = providers.fileContents(layout.projectDirectory.file(
    "libs/openhongguo-16kb-recovery.aar.buildstamp")).asText.orNull
    ?.trim()?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,120}")) } ?: "unknown"
val sdkBuildVerified = file("libs/openhongguo-16kb-recovery.aar").isFile &&
    sdkStampFile.isFile && expectedSdkStamp != "unknown" &&
    expectedSdkSha != "unknown" && actualSdkStamp == expectedSdkStamp

android {
    namespace = "com.yagay.hongguo"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.yagay.hongguo"
        minSdk = 26
        targetSdk = 36
        // Auto-update workflow supplies a monotonically increasing code.
        // Ordinary local/Debug builds retain the original development version.
        versionCode = providers.gradleProperty("appVersionCode").orNull
            ?.toIntOrNull()?.takeIf { it in 2..2100000000 } ?: 1
        versionName = providers.gradleProperty("appVersionName").orNull
            ?.takeIf { it.length in 1..80 } ?: "0.1.0-web-rewrite"
        buildConfigField("String", "APP_CHECKOUT_SHA", "\"$appCheckoutSha\"")
        buildConfigField("String", "SDK_EXPECTED_SHA", "\"$expectedSdkSha\"")
        buildConfigField("String", "SDK_BUILD_STAMP", "\"$actualSdkStamp\"")
        buildConfigField("boolean", "SDK_STAMP_MATCHES", sdkBuildVerified.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Smoke-only APK is installable on hosted x86_64 emulators.
        // Regular ARM64 Debug and Release packaging is unchanged.
        if (providers.gradleProperty("uiSmokeOnly").orNull == "true") {
            ndk { abiFilters.add("x86_64") }
        }
    }
    signingConfigs {
        create("release") {
            if (releaseSigningConfigured) {
                storeFile = file(releaseSigningValues.getValue("HG_RELEASE_STORE_FILE")!!)
                storePassword = releaseSigningValues.getValue("HG_RELEASE_STORE_PASSWORD")
                keyAlias = releaseSigningValues.getValue("HG_RELEASE_KEY_ALIAS")
                keyPassword = releaseSigningValues.getValue("HG_RELEASE_KEY_PASSWORD")
                storeType = "PKCS12"
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") { isMinifyEnabled = false }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.work:work-runtime-ktx:2.10.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-datasource:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("androidx.media3:media3-database:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Same official beilunyang/openhongguo 0.4.0 sources, rebuilt from its
    // pinned release with NDK r28+ for 16 KiB-page ARM64 devices.
    // Run scripts/build-openhongguo-16kb.sh before Gradle (CI does this).
    // Do not silently fall back to the non-aligned prebuilt Maven AAR.
    implementation(files("libs/openhongguo-16kb-recovery.aar"))
    // Override the Compose-transitive AndroidX graphics-path native library.
    implementation("androidx.graphics:graphics-path:1.1.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.79")
    implementation("org.jsoup:jsoup:1.23.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.04.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

/** Fail early on missing secrets instead of accidentally packaging an unsigned release. */
val verifyReleaseSigning by tasks.registering {
    group = "verification"
    description = "Verify the release signing environment before building."
    doLast {
        val missing = releaseSigningKeys.filter { releaseSigningValues[it].isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Release signing not configured. Missing environment variable(s): " +
                    missing.joinToString(", ")
            )
        }
        val keystore = file(releaseSigningValues.getValue("HG_RELEASE_STORE_FILE")!!)
        if (!keystore.isFile) {
            throw GradleException("Release signing keystore file was not found.")
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(verifyReleaseSigning)
}

// Shared independent-app runtime (locked YCommon source, existing app identity retained).
apply(from = rootProject.file("gradle/ycommon-runtime.gradle"))
