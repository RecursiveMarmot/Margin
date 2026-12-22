plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
// Avoid non-ASCII paths in Windows test worker classpaths.
providers.gradleProperty("marginBuildDir").orNull?.let { layout.buildDirectory.set(file(it)) }
android {
    namespace = "com.recursivemarmot.margin"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.recursivemarmot.margin"
        minSdk = 26
        targetSdk = 35
        versionCode = 42
        versionName = "1.9.3"
    }
    buildTypes.named("release") {
        isDebuggable = false
        ndk { abiFilters += "arm64-v8a" }
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        // Keep local upgrades compatible with previously installed personal builds.
        if (providers.gradleProperty("personalRelease").orNull == "true") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}
dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.datastore:datastore-preferences:1.1.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

if (providers.gradleProperty("personalRelease").orNull == "true") {
    val apk = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
    val output = rootProject.file("Margin-${android.defaultConfig.versionName}-release.apk")
    tasks.register("personalApk") {
        dependsOn("assembleRelease")
        inputs.file(apk)
        outputs.file(output)
        doLast { apk.get().asFile.copyTo(output, overwrite = true) }
    }
}
