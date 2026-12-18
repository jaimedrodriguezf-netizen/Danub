import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val versionPropsFile = rootProject.file("danub2/version.properties")

fun resolveVersion(): Pair<Int, String> {
    val props = Properties()
    if (versionPropsFile.exists()) {
        FileInputStream(versionPropsFile).use { props.load(it) }
    } else {
        props["MAJOR"] = "2"
        props["MINOR"] = "0"
        props["PATCH"] = "0"
        props["VERSION_CODE"] = "1"
    }

    var code = props.getProperty("VERSION_CODE", "1").toInt()
    val major = props.getProperty("MAJOR", "2")
    val minor = props.getProperty("MINOR", "0")
    var patch = props.getProperty("PATCH", "0").toInt()

    val isPackagingApk = gradle.startParameter.taskNames.any { task ->
        val isPackagingTask =
            task.contains("assemble", ignoreCase = true) ||
                task.contains("package", ignoreCase = true) ||
                task.contains("bundle", ignoreCase = true)
        val targetsV2App = task.startsWith(":danub2:") || task.startsWith("danub2:") || !task.contains(":")
        isPackagingTask && targetsV2App
    }

    if (isPackagingApk) {
        code += 1
        patch += 1
        props["VERSION_CODE"] = code.toString()
        props["PATCH"] = patch.toString()
        FileOutputStream(versionPropsFile).use {
            props.store(it, "Auto-incremented build version")
        }
        println("🚀 [Auto-Versioning] Incremented Danub 2 to v$major.$minor.$patch (code: $code)")
    }

    val name = "$major.$minor.$patch"
    return Pair(code, name)
}

val (appVersionCode, appVersionName) = resolveVersion()

android {
    namespace = "com.danub.v2"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.danub.v2"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.10"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")

    implementation(platform("androidx.compose:compose-bom:2024.02.02"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // In-app update downloader and strict JSON manifest parser
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")

    // On-device OCR for reading Uber offer cards
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
