import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.android.application")
}

val releaseInfo = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
android {
    namespace = "app.lantern"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "io.github.lanterncaptions.android"
        minSdk = 30
        targetSdk = 37
        versionCode = releaseInfo.getProperty("versionCode").toInt()
        versionName = releaseInfo.getProperty("versionName")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk.abiFilters += "arm64-v8a"
    }
    buildTypes.getByName("debug") {
        applicationIdSuffix = ".debug"
        versionNameSuffix = "-debug"
    }
    // A clean clone can build and test without any signing material.
    val keyDir = rootProject.file(".signing")
    if (keyDir.resolve("release.p12").isFile) {
        val local = signingConfigs.create("local") {
            storeFile = keyDir.resolve("release.p12")
            keyAlias = "lantern"
            storePassword = keyDir.resolve("password").readText().trim()
            keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = local
    }
    val generated = rootProject.file("generated")
    sourceSets["main"].assets.directories.add(generated.resolve("assets").absolutePath)
    sourceSets["androidTest"].assets.directories.add(generated.resolve("fixtures").absolutePath)
    if (providers.gradleProperty("benchmark").isPresent) {
        sourceSets["androidTest"].assets.directories.add(generated.resolve("eval").absolutePath)
    }
    androidResources.noCompress += listOf("onnx", "lex", "bin", "spm")
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(files(rootProject.file("generated/libs/sherpa.aar")))
    implementation(files(rootProject.file("generated/libs/foxlet.aar")))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
