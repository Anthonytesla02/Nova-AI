import java.io.File
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(8192)
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun ensureSherpaOnnxWakeWordAssets(projectDir: File, offline: Boolean) {
    val aarUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
    val aarSha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
    val libsDir = File(projectDir, "libs").apply { mkdirs() }
    val aarFile = File(libsDir, "sherpa-onnx-2.0.4.aar")

    if (!aarFile.exists() || sha256Hex(aarFile) != aarSha256) {
        if (offline) {
            throw GradleException("Missing $aarFile while running Gradle in offline mode.")
        }
        val tmpAar = File(libsDir, "sherpa-onnx-2.0.4.aar.part")
        URI(aarUrl).toURL().openStream().use { input ->
            tmpAar.outputStream().use { output -> input.copyTo(output) }
        }
        val actual = sha256Hex(tmpAar)
        if (actual != aarSha256) {
            tmpAar.delete()
            throw GradleException("SHA-256 mismatch for sherpa-onnx-2.0.4.aar: $actual")
        }
        tmpAar.renameTo(aarFile)
    }

    val kwsDir = File(projectDir, "src/main/assets/kws").apply { mkdirs() }
    val requiredModelFiles = listOf(
        "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
        "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
        "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    )
    if (requiredModelFiles.any { !File(kwsDir, it).exists() }) {
        if (offline) {
            throw GradleException("Missing quantized sherpa-onnx KWS model assets in $kwsDir while offline.")
        }
        val modelUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile.tar.bz2"
        val modelSha256 = "2e6ac2577310bfa2f4b6b5fab0478b868c9d0b2cb2c51b3e13b50581b588864d"
        val buildTmpDir = File(projectDir, "build/sherpa-kws-tmp").apply { mkdirs() }
        val archiveFile = File(buildTmpDir, "gigaspeech-mobile.tar.bz2")
        if (!archiveFile.exists() || sha256Hex(archiveFile) != modelSha256) {
            URI(modelUrl).toURL().openStream().use { input ->
                archiveFile.outputStream().use { output -> input.copyTo(output) }
            }
            val actual = sha256Hex(archiveFile)
            if (actual != modelSha256) {
                archiveFile.delete()
                throw GradleException("SHA-256 mismatch for sherpa-onnx KWS model archive: $actual")
            }
        }
        val extractProc = ProcessBuilder("tar", "-xjf", archiveFile.absolutePath, "-C", buildTmpDir.absolutePath)
            .inheritIO()
            .start()
        if (extractProc.waitFor() != 0) {
            throw GradleException("Failed to extract sherpa-onnx KWS model archive via tar -xjf.")
        }
        val extractedRoot = File(buildTmpDir, "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile")
        requiredModelFiles.forEach { fileName ->
            val src = File(extractedRoot, fileName)
            if (!src.exists()) {
                throw GradleException("Expected $fileName inside extracted KWS model archive.")
            }
            src.copyTo(File(kwsDir, fileName), overwrite = true)
        }
    }
}

ensureSherpaOnnxWakeWordAssets(projectDir, gradle.startParameter.isOffline)

android {
    namespace = "com.nova.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nova.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        val ciGroqKey = (System.getenv("GROQ_API_KEY") ?: "")
            .trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .trim()
        val escapedKey = ciGroqKey.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "GROQ_API_KEY", "\"$escapedKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
