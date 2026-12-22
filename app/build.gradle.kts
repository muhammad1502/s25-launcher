import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The key lives beside the repository, never in it. Without it the release build comes out unsigned, because one signed
// with some other key would not install over the app on the phone.
val keyFolder = rootDir.resolveSibling("s25-launcher-key")
val key = Properties().apply { keyFolder.resolve("key.properties").takeIf { it.exists() }?.reader()?.use(::load) }

android {
    namespace = "io.github.muhammad1502.launcher"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.github.muhammad1502.launcher"
        minSdk = 35 // the S25 Ultra shipped with Android 15
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
    }
    signingConfigs {
        if (key.isNotEmpty()) create("release") {
            storeFile = keyFolder.resolve("release.jks")
            storePassword = key.getProperty("password")
            keyAlias = key.getProperty("alias")
            keyPassword = key.getProperty("password")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("io.github.kyant0:backdrop:2.0.2")
    implementation("io.github.kyant0:shapes:1.2.1") // backdrop's own corners
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
