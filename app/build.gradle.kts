import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().also { props ->
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) props.load(propsFile.inputStream())
}

// Dictation runs on sherpa-onnx (Apache-2.0, k2-fsa): see fetchSherpaOnnx.
val sherpaOnnxVersion = "2.0.4"
val sherpaOnnxSha256 = "f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305"
val sherpaJniLibs: Provider<Directory> = layout.buildDirectory.dir("generated/sherpa-onnx/jniLibs")

android {
    namespace = "app.photon"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.photon"
        // The Light SDK requires API 34; the LP3 runs it. targetSdk stays at 35
        // to avoid opting into newer runtime behaviour changes.
        minSdk = 34
        targetSdk = 35
        // Overridable from CI: the release workflow passes -PversionCodeOverride
        // and -PversionNameOverride derived from the git tag. Falls back to the
        // baked-in values for local debug builds.
        versionCode = (project.findProperty("versionCodeOverride") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionNameOverride") as String?) ?: "0.0.0-dev"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("release") {
            keyAlias     = keystoreProps.getProperty("keyAlias")     ?: System.getenv("KEY_ALIAS")
            keyPassword  = keystoreProps.getProperty("keyPassword")  ?: System.getenv("KEY_PASSWORD")
            storePassword= keystoreProps.getProperty("storePassword")?: System.getenv("KEYSTORE_PASSWORD")
            storeFile    = (keystoreProps.getProperty("storeFile")   ?: System.getenv("KEYSTORE_PATH"))
                               ?.let { rootProject.file(it) }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // Opt-in debuggable release (-PdebuggableRelease=true) for on-device
            // DB inspection without a key change / relink. Off by default.
            isDebuggable = (project.findProperty("debuggableRelease") as String?)?.toBoolean() ?: false
            // Minify disabled: Signal's libsignal/Jackson code relies on
            // reflection and field-name serialization that R8 would strip or
            // rename, breaking the protocol at runtime (see AndroidRecordFix and
            // the reflective serviceRequest calls in SignalConfig). APK size is
            // dominated by native libs anyway.
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // `-Pscreenshots` has StoreScreenshots render the catalogue's
            // screenshots into docs/screenshots; without it that class skips.
            if (project.hasProperty("screenshots")) {
                all {
                    it.systemProperty("photon.screenshots", rootProject.file("docs/screenshots").absolutePath)
                    it.outputs.upToDateWhen { false }
                }
            }
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // libsignal's Native loader tries signal_jni_testing before
            // signal_jni, so shipping the test build means it's the one that
            // runs. Nothing in Turasa or Photon uses its testing-only entry
            // points.
            excludes += "**/libsignal_jni_testing.so"
        }
        resources {
            // libsignal-client (pulled in for libsignal's Java API) bundles
            // macOS, Windows and Linux natives that Android never loads.
            excludes += listOf(
                "*.dylib", "**/*.dylib",
                "*.dll", "**/*.dll",
                "libsignal_jni*.so",
            )
        }
    }

    // sherpa-onnx's native libraries, for dictation (see fetchSherpaOnnx).
    sourceSets["main"].jniLibs.srcDir(sherpaJniLibs)
}

// Dictation runs on sherpa-onnx (Apache-2.0, k2-fsa). Its Kotlin API is vendored
// in com.k2fsa.sherpa.onnx; its two native libraries come from the project's own
// Android release archive, checked against this hash, so no binary is committed.

val fetchSherpaOnnx by tasks.registering {
    val archive = layout.buildDirectory.file("downloads/sherpa-onnx-v$sherpaOnnxVersion-android.tar.bz2")
    val out = sherpaJniLibs
    inputs.property("version", sherpaOnnxVersion)
    inputs.property("sha256", sherpaOnnxSha256)
    outputs.dir(out)
    doLast {
        val file = archive.get().asFile
        fun sha(f: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (!file.exists() || sha(file) != sherpaOnnxSha256) {
            file.parentFile.mkdirs()
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/sherpa-onnx-v$sherpaOnnxVersion-android.tar.bz2"
            val connection = URI(url).toURL().openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }
            connection.getInputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            check(sha(file) == sherpaOnnxSha256) { "sherpa-onnx archive doesn't match its pinned SHA-256" }
        }
        val dir = out.get().asFile.resolve("arm64-v8a")
        dir.deleteRecursively()
        dir.mkdirs()
        project.copy {
            from(project.tarTree(project.resources.bzip2(file))) {
                include("**/arm64-v8a/libsherpa-onnx-jni.so", "**/arm64-v8a/libonnxruntime.so")
                eachFile { path = name }
                includeEmptyDirs = false
            }
            into(dir)
        }
        check(dir.resolve("libsherpa-onnx-jni.so").exists() && dir.resolve("libonnxruntime.so").exists())
    }
}

tasks.named("preBuild") { dependsOn(fetchSherpaOnnx) }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Light SDK UI (LightTheme, LightText, LightTopBar, ...), substituted with
    // the third_party/light-sdk submodule's :sdk:ui project in settings.gradle.kts.
    // sdk-ui pulls in CameraX and ML Kit barcode scanning for its
    // LightQrCodeScanner. Photon never scans (it only draws QR codes, with
    // zxing in QrUtils), so drop them along with the Play services, Firebase
    // and Google data-transport (usage reporting) libraries that only ML Kit
    // brings in: that removes MlKitInitProvider, the transport services and
    // ~4.7 MB of libbarhopper_v3.so. Never call LightQrCodeScanner. The
    // excludes apply through the composite-build substitution.
    implementation("com.thelightphone:sdk-ui:0.2.0") {
        exclude(group = "com.google.mlkit")
        exclude(group = "androidx.camera")
        exclude(group = "com.google.android.gms")
        exclude(group = "com.google.android.datatransport")
        exclude(group = "com.google.firebase")
        exclude(group = "com.google.android.odml")
    }

    // Versions track the Light SDK's catalog where both use a library.
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Unpacks the dictation model's .tar.bz2 download.
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("com.google.zxing:core:3.5.3")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")

    // Signal protocol + service layer
    implementation("com.github.turasa:signal-service-java:2.15.3_unofficial_143") {
        exclude(group = "org.signal", module = "libsignal-client")
    }
    implementation("org.signal:libsignal-android:0.92.1")
    // Signal voice calls (signal/calls). 2.78.2 is what Signal-Android ships and
    // the newest with a public source tag. Its AAR asks for no permissions.
    implementation("org.signal:ringrtc-android:2.78.2")

    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core:1.6.1")
}
