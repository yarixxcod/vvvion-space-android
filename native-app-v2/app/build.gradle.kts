plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "space.vvvion.shell"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "space.vvvion.shell"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "2.0.0"
        ndk { abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a")) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; resValues = true }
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
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            matchingFallbacks.add("release")
            signingConfig = signingConfigs.getByName("debug")
            resValue("string", "app_name", "VVVion Native Preview")
        }
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = true }
}
dependencies {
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
