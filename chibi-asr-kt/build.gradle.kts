plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

kotlin {
    jvmToolchain(17)
}
