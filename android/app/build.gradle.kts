import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// One version for every platform: read it from the web app's package.json.
val packageJson = JsonSlurper().parse(rootProject.file("../package.json")) as Map<*, *>
val appVersion = packageJson["version"] as String

/** "1.2.3" → 10203, so every release has a larger versionCode. */
fun versionCodeOf(version: String): Int {
    val (major, minor, patch) = version.split(".").map { it.takeWhile(Char::isDigit).toInt() }
    return major * 10000 + minor * 100 + patch
}

// Release signing comes from android/keystore.properties (not in git):
//   storeFile=release.keystore
//   storePassword=…
//   keyAlias=stash
//   keyPassword=…
// Without it, release builds are signed with the debug key, which is fine
// for trying the app but can't update an install signed with the real key.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) } }

android {
    namespace = "io.github.pustal.stashwebos"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.pustal.stashwebos"
        // Android 6.0 (2015): the oldest the AndroidX libraries below support.
        // Its WebView updates from the Play Store, so hls.js runs there too.
        minSdk = 23
        targetSdk = 36
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // The web app itself: `npm run build` writes it to ../dist, and it is
    // packed into the APK's assets as it is.
    sourceSets["main"].assets.srcDir(rootProject.file("../dist"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        // The Android TV banner only exists at xhdpi, as Google's TV guidelines ask.
        disable += "IconMissingDensityFolder"
    }
}

base {
    archivesName.set("io.github.pustal.stashwebos_$appVersion")
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.13.0")
    // Media session and media-style notification (MediaNotifier.kt).
    implementation("androidx.media:media:1.8.0")
    implementation("androidx.core:core-ktx:1.17.0") // 1.18+ needs Android Gradle plugin 9
    // Serves the bundled web app from an https:// address (see MainActivity).
    implementation("androidx.webkit:webkit:1.14.0") // 1.15+ needs Android 7 (minSdk 24)
    // Plays scenes natively under the page (NativeVideo.kt): progressive
    // files and HLS transcodes, the surface and subtitles.
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
}

// The release APK also goes to ../out, next to the webOS .ipk:
// out/io.github.pustal.stashwebos_<version>.apk
val copyReleaseApk by tasks.registering(Copy::class) {
    from(layout.buildDirectory.dir("outputs/apk/release"))
    include("*.apk")
    into(rootProject.file("../out"))
    rename { "io.github.pustal.stashwebos_$appVersion.apk" }
}
afterEvaluate {
    tasks.named("assembleRelease") { finalizedBy(copyReleaseApk) }
}

// Refuse to pack an APK without the web app in it.
tasks.named("preBuild") {
    doFirst {
        if (!rootProject.file("../dist/index.html").exists()) {
            throw GradleException("../dist is empty: run `npm run build` in the project root first (or `npm run android`).")
        }
    }
}
