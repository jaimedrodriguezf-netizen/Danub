import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-kapt")
}

val versionPropsFile = rootProject.file("version.properties")

fun resolveVersion(): Pair<Int, String> {
    val props = Properties()
    if (versionPropsFile.exists()) {
        FileInputStream(versionPropsFile).use { props.load(it) }
    } else {
        props["MAJOR"] = "1"
        props["MINOR"] = "0"
        props["PATCH"] = "0"
        props["VERSION_CODE"] = "1"
    }

    var code = props.getProperty("VERSION_CODE", "1").toInt()
    val major = props.getProperty("MAJOR", "1")
    val minor = props.getProperty("MINOR", "0")
    var patch = props.getProperty("PATCH", "0").toInt()

    val isPackagingApk = gradle.startParameter.taskNames.any { task ->
        val targetsV1App = !task.startsWith(":danub2:") && !task.startsWith("danub2:")
        val isAppPackagingTask =
            task.contains("assemble", ignoreCase = true) ||
                task.contains("package", ignoreCase = true) ||
                task.contains("bundle", ignoreCase = true)
        isAppPackagingTask && targetsV1App
    }

    if (isPackagingApk) {
        code += 1
        patch += 1
        props["VERSION_CODE"] = code.toString()
        props["PATCH"] = patch.toString()
        FileOutputStream(versionPropsFile).use {
            props.store(it, "Auto-incremented build version")
        }
        println("🚀 [Auto-Versioning] Incremented to v$major.$minor.$patch (code: $code)")
    }

    val name = "$major.$minor.$patch"
    return Pair(code, name)
}

val (appVersionCode, appVersionName) = resolveVersion()

android {
    namespace = "com.uberprofit.calculator"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.uberprofit.calculator"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Room Database (Local Offline Storage)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    // WorkManager (Background Cloud Sync)
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // HTTP & JSON Client for Supabase REST API
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")

    // ML Kit Text Recognition (OCR)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.0")

    // Unit testing & TDD
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test")

    // Cross-App & System UI Testing (UI Automator)
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("androidx.test:rules:1.5.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}

tasks.register("copyToDist") {
    doLast {
        val apk = file("build/outputs/apk/debug/app-debug.apk")
        val danubApk = rootProject.file("dist/danub.apk")
        val distHtml = rootProject.file("dist/index.html")
        if (apk.exists()) {
            apk.copyTo(danubApk, overwrite = true)
            println("📦 [Dist] Copied updated APK (v$appVersionName) to dist/danub.apk")

            if (distHtml.exists()) {
                val htmlContent = distHtml.readText()
                val updatedHtml = htmlContent.replace(
                    Regex("""<div class="badge">.*?</div>"""),
                    """<div class="badge">v$appVersionName • APK Debug (Build $appVersionCode)</div>"""
                )
                distHtml.writeText(updatedHtml)
                println("🌐 [Dist] Updated dist/index.html with v$appVersionName (Build $appVersionCode)")
            }
        }
    }
}

afterEvaluate {
    tasks.findByName("assembleDebug")?.finalizedBy("copyToDist")
}
