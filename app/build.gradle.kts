import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

/**
 * Release signing key, read from keystore.properties in the project root (never committed).
 * See keystore.properties.example. Without it, release builds fall back to the debug key so
 * anyone can still build and try the app.
 */
val releaseSigning: Properties? = rootProject.file("keystore.properties")
  .takeIf { it.isFile }
  ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
  namespace = "tw.focuslock.app"
  // Compile against Android 17 APIs (required by Material 3 Adaptive); behaviour targets Android 16.
  compileSdk = 37

  defaultConfig {
    applicationId = "tw.timelock.app"
    // Android 8.0+: adaptive icons, notification channels and TYPE_APPLICATION_OVERLAY.
    minSdk = 26
    // Android 16 (One UI 8).
    targetSdk = 36
    versionCode = 4
    versionName = "1.2.1"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Traditional Chinese and English: drop every other locale that libraries bring in.
  androidResources {
    localeFilters += listOf("zh-rTW", "en")
  }

  signingConfigs {
    if (releaseSigning != null) {
      create("release") {
        storeFile = file(releaseSigning.getProperty("storeFile").replaceFirst("~", System.getProperty("user.home")))
        storePassword = releaseSigning.getProperty("storePassword")
        keyAlias = releaseSigning.getProperty("keyAlias")
        keyPassword = releaseSigning.getProperty("keyPassword") ?: releaseSigning.getProperty("storePassword")
      }
    }
  }

  buildTypes {
    release {
      // R8 full mode: shrink, optimize and obfuscate code, then shrink resources.
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // The release key when keystore.properties exists, otherwise the local debug key.
      signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.service)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.material3.adaptive)
  implementation(libs.androidx.material3.adaptive.navigation3)
  debugImplementation(libs.androidx.compose.ui.tooling)

  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlinx.coroutines.android)

  // Installs the baseline profile (ours + the Compose libraries') at install time.
  implementation(libs.androidx.profileinstaller)

  testImplementation(libs.junit)
}
