plugins {
    alias(libs.plugins.android.library)
    id("boltffi-android")
    id("android-maven-publish")
    id("chibi-model-resources")
}

group = rootProject.group
version = rootProject.version

android {
    namespace = "io.github.zhuolabs.chibi.asr"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        minSdk = 24
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

boltFfiAndroid {
    crateDirectory.set(layout.projectDirectory.dir("../chibi-asr-binding"))
}

chibiModels {
    resourcePath.set("chibi/asr")
}

androidMaven {
    name.set("Chibi ASR for Android")
    description.set("Offline Japanese speech recognition for Android")
    repositoryUrl.set("https://github.com/zhuolabs/chibi-runtime-android")
    licenseName.set("Apache License, Version 2.0")
    licenseUrl.set("https://www.apache.org/licenses/LICENSE-2.0")
}
