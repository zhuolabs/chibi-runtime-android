plugins {
    alias(libs.plugins.kotlin.jvm)
    `maven-publish`
}

dependencies {
    testImplementation(project(":chibi-tts-jvm"))
}
