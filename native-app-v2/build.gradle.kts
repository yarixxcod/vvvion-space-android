buildscript {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}") }
}
plugins {
    alias(libs.plugins.android.app) apply false
    alias(libs.plugins.compose.compiler) apply false
}
