plugins {
  alias(libs.plugins.android.application)   // AGP 9: Kotlin is built in
  alias(libs.plugins.kotlin.compose)
}

// One fixed key for every build, so each new APK installs over the previous one. It is committed to this PUBLIC repository
// at the owner's explicit request (2026-12-14): install only APKs built by this repository.
// The builder (CI) raises this on every build: Android refuses an update whose versionCode is not higher than the installed one.
val aminVersionCode = providers.gradleProperty("aminVersionCode").orNull?.toIntOrNull() ?: 1

android {
  namespace = "ma.amin.aisearch"
  compileSdk = 37

  defaultConfig {
    applicationId = "ma.amin.aisearch"
    minSdk = 26
    targetSdk = 36
    versionCode = aminVersionCode
    versionName = "0.1.0"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("amin") {
      storeFile = rootProject.file("signing/amin-release.jks")
      storePassword = "a2503bc84f9a8b0cf45e1c93aab9329b"
      keyAlias = "amin"
      keyPassword = "a2503bc84f9a8b0cf45e1c93aab9329b"
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = signingConfigs.getByName("amin")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures { compose = true }
  packaging { jniLibs { useLegacyPackaging = true } }
  lint { error += setOf("HardcodedText") }
}

dependencies {
  implementation(project(":core"))
  implementation(libs.androidx.core.ktx)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.ui)
  implementation(libs.androidx.ui.graphics)
  implementation(libs.androidx.material3)
  implementation(libs.androidx.material.icons)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.sqlite.bundled)
  implementation(libs.mlkit.text)

  // On-device tests only (emulator job in CI); nothing here goes into the released APK.
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation("androidx.compose.ui:ui-test-junit4")
  androidTestImplementation("androidx.test:runner:1.7.0")
  androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
  androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
