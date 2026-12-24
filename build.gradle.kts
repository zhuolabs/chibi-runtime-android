plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.compose.compiler) apply false
}

group = "io.github.zhuolabs"
version = providers.gradleProperty("chibiVersion").getOrElse("0.1.0-SNAPSHOT")
