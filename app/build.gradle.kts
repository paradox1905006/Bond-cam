import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing comes from keystore.properties (git-ignored) or environment variables.
// With neither present, assembleRelease still works and produces an unsigned APK.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(prop: String, env: String): String? =
    keystoreProps.getProperty(prop) ?: System.getenv(env)

android {
    namespace = "com.dparadox.bondcam"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dparadox.bondcam"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.3.0"
    }

    signingConfigs {
        val storePath = signingValue("storeFile", "BONDCAM_STORE_FILE")
        if (storePath != null) {
            create("release") {
                storeFile = file(storePath)
                storePassword = signingValue("storePassword", "BONDCAM_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "BONDCAM_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "BONDCAM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // TDLib and FFmpegKit are ~20 MB of native code per CPU type; the target phone is arm64.
            ndk { abiFilters += listOf("arm64-v8a") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Keep only the UI languages the app (and its libraries) really need; drops ~80 unused locale string tables.
    androidResources {
        localeFilters += listOf("en", "bn")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Build-time metadata that is useless inside the APK.
        resources.excludes += listOf("/DebugProbesKt.bin", "/kotlin-tooling-metadata.json", "/META-INF/*.kotlin_module")
        // The ffmpeg executable (libffmpeg.so) must be extracted to disk to be run.
        jniLibs.useLegacyPackaging = true
    }

    // Optional local libraries dropped in app/libs (for example tdlib.aar). Missing files are fine.
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:security"))
    implementation(project(":core:designsystem"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.ui)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // FFmpeg for recording: downloaded automatically by Gradle from Maven Central, no manual step.
    // Used through reflection (FfmpegKitToolkit); a self-built libffmpeg.so in jniLibs wins if present.
    implementation(libs.ffmpeg.kit)

    // TDLib for Telegram: downloaded automatically by Gradle (JitPack, see settings.gradle.kts).
    // Loaded by reflection (TdlibGateway). To use your own build instead, remove the next line and put
    // your AAR in app/libs (it must contain org.drinkless.tdlib.JsonClient and libtdjni.so).
    implementation(libs.tdlib)

    // Optional local libraries from app/libs. Do not keep a second TDLib AAR here while the line above is active
    // (duplicate classes).
    val localLibs = file("libs").listFiles { f -> f.extension == "aar" || f.extension == "jar" }
    localLibs?.forEach { implementation(files(it)) }

    testImplementation(project(":core:testing"))
    testImplementation(libs.turbine)
    // Portable HTTP fixture for Android JVM unit tests.
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
