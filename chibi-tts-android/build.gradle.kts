plugins {
    alias(libs.plugins.android.library)
}

apply(from = rootProject.file("gradle/chibi-publishing.gradle"))

kotlin {
    jvmToolchain(17)
}
