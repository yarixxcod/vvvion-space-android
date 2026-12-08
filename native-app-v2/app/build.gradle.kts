import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose.compiler)
}

// Deliberately use the same pinned and checksum-verified core as android-4.
val nativeVpnBundle = rootProject.layout.projectDirectory.dir("../android/app/build/vpn")
val nativeVpnCore = nativeVpnBundle.file("libbox.aar")
val nativeVpnAssets = nativeVpnBundle.dir("assets")

android {
    namespace = "space.vvvion.shell"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "space.vvvion.shell"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "2.0.1"
        ndk { abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a")) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; resValues = true }
    sourceSets.getByName("main").assets.srcDir(nativeVpnAssets)
    androidResources.noCompress.add("srs")
    val releaseFile = providers.environmentVariable("VV_NATIVE_KEYSTORE").orNull
    signingConfigs {
        if (releaseFile != null) create("nativeDelivery") {
            storeFile = file(releaseFile)
            storePassword = providers.environmentVariable("VV_NATIVE_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("VV_NATIVE_ALIAS").get()
            keyPassword = providers.environmentVariable("VV_NATIVE_KEY_PASSWORD").get()
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("nativeDelivery")
        }
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview.connect"
            versionNameSuffix = "-preview"
            matchingFallbacks.add("release")
            signingConfig = signingConfigs.getByName("debug")
            resValue("string", "app_name", "VVVion Native Connect Preview")
        }
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = true }
}
val verifyConnectInputs by tasks.registering {
    doLast {
        require(nativeVpnCore.asFile.isFile && nativeVpnAssets.dir("vpn-rules").asFile.isDirectory) {
            "Prepare and verify the pinned VVVion Connect core and routing assets before building Native."
        }
        val recorded = nativeVpnBundle.file("libbox.sha256").asFile
        require(recorded.isFile) { "Missing pinned VVVion Connect checksum." }
        val wanted = recorded.readText(Charsets.US_ASCII).trim().substringBefore(' ')
        require(wanted.matches(Regex("[a-f0-9]{64}"))) { "Invalid VVVion Connect SHA-256 manifest." }
        val digest = MessageDigest.getInstance("SHA-256")
        nativeVpnCore.asFile.inputStream().buffered().use { input ->
            val bytes = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        require(actual == wanted) { "VVVion Connect core checksum mismatch." }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(verifyConnectInputs) }

dependencies {
    implementation(files(nativeVpnCore))
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.coroutines.android)
    testImplementation(libs.test.junit)
    testImplementation(libs.test.json)
}
