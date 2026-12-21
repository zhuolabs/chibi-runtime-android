import java.util.Locale

plugins {
    alias(libs.plugins.kotlin.jvm)
    `maven-publish`
}

val desktopTargets = mapOf(
    "linux-x86_64" to ("x86_64-unknown-linux-gnu" to "libchibi_tts_binding.so"),
    "linux-aarch64" to ("aarch64-unknown-linux-gnu" to "libchibi_tts_binding.so"),
    "macos-x86_64" to ("x86_64-apple-darwin" to "libchibi_tts_binding.dylib"),
    "macos-aarch64" to ("aarch64-apple-darwin" to "libchibi_tts_binding.dylib"),
    "windows-x86_64" to ("x86_64-pc-windows-msvc" to "chibi_tts_binding.dll"),
)
val nativePrefix = "chibi/tts/native"
val prebuiltNatives = providers.gradleProperty("chibiDesktopNatives")
val nativeResources = layout.buildDirectory.dir("generated/chibi/desktopNatives")
val binding = rootProject.layout.projectDirectory.dir("chibi-tts-binding")

val hostPlatform = providers.systemProperty("os.name").zip(providers.systemProperty("os.arch")) { system, cpu ->
    val os = system.lowercase(Locale.ROOT)
    val platform = when {
        os.startsWith("linux") -> "linux"
        os.startsWith("mac") || os.startsWith("darwin") -> "macos"
        os.startsWith("windows") -> "windows"
        else -> error("Unsupported OS for Chibi TTS JNI: $os")
    }
    val arch = when (val name = cpu.lowercase(Locale.ROOT)) {
        "amd64", "x86_64" -> "x86_64"
        "arm64", "aarch64" -> "aarch64"
        else -> name
    }
    "$platform-$arch"
}

val buildDesktopRust by tasks.registering(Exec::class) {
    val host = hostPlatform.get()
    val (target, filename) = checkNotNull(desktopTargets[host]) { "Unsupported Chibi TTS host: $host" }
    val targetDirectory = rootProject.file(providers.environmentVariable("CARGO_TARGET_DIR")
        .getOrElse(binding.dir("target").asFile.absolutePath))
    inputs.files(fileTree(binding) { include("Cargo.toml", "Cargo.lock", "build.rs", "uniffi.toml", "src/**") },
        rootProject.file("gradle/uniffi-build.rs"))
    outputs.file(targetDirectory.resolve("$target/release/$filename"))
    workingDir(binding)
    commandLine("cargo", "build", "--release", "--locked", "--target", target,
        "--target-dir", targetDirectory.absolutePath)
}

val stageDesktopNative by tasks.registering(Sync::class) {
    into(nativeResources)
    val prebuilt = prebuiltNatives.orNull
    if (prebuilt != null) {
        val directory = file(prebuilt)
        val nativeFiles = desktopTargets.map { (platform, target) -> "$nativePrefix/$platform/${target.second}" }
        from(directory) { include(nativeFiles) }
        doFirst {
            nativeFiles.forEach { path ->
                check(directory.resolve(path).isFile) { "Missing desktop JNI artifact: $path" }
            }
        }
    } else {
        from(buildDesktopRust) { into("$nativePrefix/${hostPlatform.get()}") }
    }
}

kotlin {
    jvmToolchain(17)
    sourceSets.named("main") { kotlin.srcDir(tasks.named("generateKotlinBindings")) }
}

sourceSets.named("main") {
    resources.srcDir(tasks.named("fetchModels"))
    resources.srcDir(stageDesktopNative)
    resources.srcDir(rootProject.file("chibi-tts-android/src/main/assets"))
}

java { withSourcesJar() }
tasks.named<Jar>("sourcesJar") { exclude("chibi/**") }

tasks.register<JavaExec>("smokeTest") {
    group = "verification"
    val jar = tasks.named<Jar>("jar")
    dependsOn(jar, tasks.named("testClasses"))
    classpath(jar.flatMap { it.archiveFile }, sourceSets.test.get().output, configurations.testRuntimeClasspath)
    mainClass.set("io.github.zhuolabs.chibi.tts.PackagedTtsSmokeKt")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "io.github.zhuolabs"
            artifactId = "chibi-tts-jvm"
            version = providers.gradleProperty("chibiVersion").getOrElse("0.1.0-SNAPSHOT")
            from(components["java"])
            pom {
                name = "Chibi TTS for JVM"
                description = "Offline Japanese speech synthesis for desktop JVM"
                url = "https://github.com/zhuolabs/chibi-runtime-android"
                licenses {
                    license {
                        name = "Apache License, Version 2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0"
                    }
                }
            }
        }
    }
    repositories {
        maven {
            name = "staging"
            url = layout.buildDirectory.dir("maven").get().asFile.toURI()
        }
    }
}
