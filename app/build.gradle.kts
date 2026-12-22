plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "com.example.chibiruntime"
  compileSdk = 36
  defaultConfig {
    applicationId = "io.github.zhuolabs.chibi.sample"
    minSdk = 24
    ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    targetSdk = 36
    versionCode = 1
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    versionName = providers.gradleProperty("chibiVersion").getOrElse("0.1.0-SNAPSHOT")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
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
  implementation(project(":chibi-tts-android"))
  implementation(project(":chibi-asr-android"))
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)

  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.junit)
}
