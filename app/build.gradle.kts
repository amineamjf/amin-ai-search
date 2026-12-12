plugins {
  alias(libs.plugins.android.application)   // AGP 9: Kotlin is built in
  alias(libs.plugins.kotlin.compose)
}

// A signing key is used only when the builder supplies one (-PaminKeystore=... plus passwords); otherwise the release APK is
// signed with the debug key, which installs fine for personal use but must not be used to publish updates.
val aminKeystore = providers.gradleProperty("aminKeystore").orNull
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
    if (aminKeystore != null) {
      create("amin") {
        storeFile = file(aminKeystore)
        storePassword = providers.gradleProperty("aminKeystorePassword").get()
        keyAlias = providers.gradleProperty("aminKeyAlias").get()
        keyPassword = providers.gradleProperty("aminKeyPassword").get()
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = if (aminKeystore != null) signingConfigs.getByName("amin") else signingConfigs.getByName("debug")
    }
    // Side-by-side QA install: a distinct package name and the public debug key ensure this build
    // cannot replace the user's existing production app or access its private app data.
    create("qa") {
      initWith(getByName("release"))
      applicationIdSuffix = ".test"
      versionNameSuffix = "-test"
      isDebuggable = true
      signingConfig = signingConfigs.getByName("debug")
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

  // On-device tests only (emulator job in CI); nothing here goes into the released APK.
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation("androidx.compose.ui:ui-test-junit4")
  androidTestImplementation("androidx.test:runner:1.7.0")
  androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
  androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
