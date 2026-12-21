import java.util.Locale
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import groovy.json.JsonSlurper
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.inject.Inject
import org.gradle.process.ExecOperations

import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import org.gradle.api.publish.PublishingExtension

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.compose.compiler) apply false
  alias(libs.plugins.kotlin.jvm) apply false
}

abstract class GenerateWithExec : Exec() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val jniLibrary: Property<String>

    @get:Input
    @get:Optional
    abstract val sharedPackage: Property<String>

    @get:Input
    @get:Optional
    abstract val desktopEngine: Property<String>

    @get:InputFile
    @get:Optional
    abstract val desktopLoaderTemplate: RegularFileProperty

    @TaskAction
    override fun exec() {
        val output = outputDirectory.get().asFile
        output.deleteRecursively()
        super.exec()
        // UniFFI 0.33 hardcodes its shared Kotlin/JNI package. Each engine needs its own copy.
        val engine = desktopEngine.orNull
        sharedPackage.orNull?.let { packageName ->
            output.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { source ->
                var code = source.readText()
                    .replace("package uniffi\n", "package $packageName\n")
                    .replace(Regex("""(?<![\w.])uniffi\."""), "$packageName.")
                if (engine != null &&
                    source.relativeTo(output).invariantSeparatorsPath == "uniffi/Uniffi.kt") {
                    val nativeLoad = "System.loadLibrary(\"chibi_${engine}_binding\")"
                    check(nativeLoad in code) { "UniFFI no longer generates the expected $engine loader" }
                    code = code.replace(nativeLoad, "io.github.zhuolabs.chibi.$engine.JvmNativeLibrary.load()")
                }
                source.writeText(code)
            }
        }
        if (engine != null) {
            val loader = output.resolve("io/github/zhuolabs/chibi/$engine/JvmNativeLibrary.kt")
            loader.parentFile.mkdirs()
            loader.writeText(desktopLoaderTemplate.get().asFile.readText().replace("@engine@", engine))
        }
        // cargo-ndk also copies shared-library outputs from upstream Wasm crates.
        jniLibrary.orNull?.let { name ->
            output.walkTopDown().filter { it.isFile && it.extension == "so" && it.name != name }
                .forEach { check(it.delete()) { "Could not remove $it" } }
        }
    }
}

abstract class DownloadAssets : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val models: ListProperty<String>

    @get:Input
    abstract val assetPath: Property<String>

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun download() {
        val output = outputDirectory.get().dir(assetPath.get()).asFile.apply { mkdirs() }
        models.get().forEach { entry ->
            val (url, expectedHash) = entry.split(" ")
            val file = output.resolve(url.substringAfterLast('/'))
            val temporary = Files.createTempFile(output.toPath(), file.name, ".part")
            try {
                execOperations.exec {
                    commandLine("curl", "--fail", "--location", "--silent", "--show-error",
                        "--retry", "3", "--output", temporary.toString(), url)
                }
                val hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(temporary))
                    .joinToString("") { "%02x".format(it) }
                check(hash == expectedHash) { "SHA-256 mismatch for ${file.name}" }
                Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }
}


val cargoTools = layout.buildDirectory.dir("cargo-tools")
val windows = System.getProperty("os.name").startsWith("Windows")

fun cargoTool(crate: String, version: String) = tasks.register<Exec>("install-$crate") {
    inputs.property("version", version)
    outputs.file(cargoTools.map { it.file("bin/$crate" + if (windows) ".exe" else "") })
    commandLine("cargo", "install", crate, "--version", version, "--locked", "--root", cargoTools.get().asFile)
}

val installBindgen = cargoTool("uniffi-bindgen-kotlin-jni", "0.33.0")
val installNdk = cargoTool("cargo-ndk", "4.1.2")

fun Project.bindingSources(engine: String) = files(
    fileTree(rootProject.layout.projectDirectory.dir("chibi-$engine-binding")) {
        include("Cargo.toml", "Cargo.lock", "uniffi.toml", "build.rs", "src/**")
    },
    rootProject.file("gradle/uniffi-build.rs"),
)

fun Project.generateBindings(engine: String, desktop: Boolean = false) =
    tasks.register<GenerateWithExec>("generateKotlinBindings") {
        val bindingName = "chibi-$engine-binding"
        val output = layout.buildDirectory.dir("generated/chibi/kotlin")
        dependsOn(installBindgen)
        sharedPackage.set("chibi${engine}uniffi")
        if (desktop) {
            desktopEngine.set(engine)
            desktopLoaderTemplate.set(rootProject.layout.projectDirectory.file("gradle/JvmNativeLibrary.kt.template"))
        }
        inputs.files(bindingSources(engine))
        outputDirectory.set(output)
        workingDir(rootProject.layout.projectDirectory.dir(bindingName))
        commandLine(installBindgen.get().outputs.files.singleFile,
            "bindings", "src:$bindingName", output.get().asFile)
    }

fun Project.downloadModels(engine: String, manifest: RegularFile) =
    tasks.register<DownloadAssets>("fetchModels") {
        val modelManifest = providers.fileContents(manifest).asText
        models.set(modelManifest.map { contents ->
            (JsonSlurper().parseText(contents) as List<*>).map { entry ->
                @Suppress("UNCHECKED_CAST")
                val model = entry as Map<String, *>
                "https://huggingface.co/${model.getValue("repository")}/resolve/" +
                    "${model.getValue("revision")}/${model.getValue("path")} ${model.getValue("sha256")}"
            }
        })
        assetPath.set("chibi/$engine")
        outputDirectory.set(layout.buildDirectory.dir("generated/chibi/assets"))
    }

configure(listOf(project(":chibi-tts-jvm"), project(":chibi-asr-jvm"))) {
    pluginManager.withPlugin("maven-publish") {
        val engine = project.name.split('-')[1]
        val generateKotlin = generateBindings(engine, desktop = true)
        val fetchModels = downloadModels(engine, rootProject.layout.projectDirectory.file("chibi-$engine-android/models.json"))

        val desktopTargets = mapOf(
            "linux-x86_64" to ("x86_64-unknown-linux-gnu" to "libchibi_${engine}_binding.so"),
            "linux-aarch64" to ("aarch64-unknown-linux-gnu" to "libchibi_${engine}_binding.so"),
            "macos-x86_64" to ("x86_64-apple-darwin" to "libchibi_${engine}_binding.dylib"),
            "macos-aarch64" to ("aarch64-apple-darwin" to "libchibi_${engine}_binding.dylib"),
            "windows-x86_64" to ("x86_64-pc-windows-msvc" to "chibi_${engine}_binding.dll"),
        )
        val nativePrefix = "chibi/$engine/native"
        val prebuiltNatives = providers.gradleProperty("chibiDesktopNatives")
        val nativeResources = layout.buildDirectory.dir("generated/chibi/desktopNatives")
        val binding = rootProject.layout.projectDirectory.dir("chibi-$engine-binding")

        val hostPlatform = providers.systemProperty("os.name").zip(providers.systemProperty("os.arch")) { system, cpu ->
            val os = system.lowercase(Locale.ROOT)
            val platform = when {
                os.startsWith("linux") -> "linux"
                os.startsWith("mac") || os.startsWith("darwin") -> "macos"
                os.startsWith("windows") -> "windows"
                else -> error("Unsupported OS for Chibi $engine JNI: $os")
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
            val (target, filename) = checkNotNull(desktopTargets[host]) { "Unsupported Chibi $engine host: $host" }
            val targetDirectory = rootProject.file(providers.environmentVariable("CARGO_TARGET_DIR")
                .getOrElse(binding.dir("target").asFile.absolutePath))
            inputs.files(bindingSources(engine))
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

        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(17)
            sourceSets.named("main") { kotlin.srcDir(generateKotlin) }
        }

        val javaSources = extensions.getByType<SourceSetContainer>()
        javaSources.named("main") {
            resources.srcDir(fetchModels)
            resources.srcDir(stageDesktopNative)
            resources.srcDir(rootProject.file("chibi-$engine-android/src/main/assets"))
        }

        extensions.configure<JavaPluginExtension> { withSourcesJar() }
        tasks.named<Jar>("sourcesJar") { exclude("chibi/**") }

        tasks.register<JavaExec>("smokeTest") {
            group = "verification"
            val jar = tasks.named<Jar>("jar")
            dependsOn(jar, tasks.named("testClasses"))
            classpath(jar.flatMap { it.archiveFile }, javaSources.named("test").get().output,
                configurations.named("testRuntimeClasspath"))
            mainClass.set("io.github.zhuolabs.chibi.$engine.Packaged${engine.replaceFirstChar { it.uppercase() }}SmokeKt")
            javaLauncher.set(project.extensions.getByType<JavaToolchainService>().launcherFor {
                languageVersion.set(JavaLanguageVersion.of(17))
            })
        }

        extensions.configure<PublishingExtension> {
            publications {
                register<MavenPublication>("release") {
                    groupId = "io.github.zhuolabs"
                    artifactId = project.name
                    version = providers.gradleProperty("chibiVersion").getOrElse("0.1.0-SNAPSHOT")
                    from(components["java"])
                    pom {
                        name = "Chibi ${engine.uppercase()} for JVM"
                        description = "Offline Japanese speech ${if (engine == "tts") "synthesis" else "recognition"} for desktop JVM"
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
    }
}

configure(listOf(project(":chibi-tts-android"), project(":chibi-asr-android"))) {
    pluginManager.withPlugin("maven-publish") {
        val engine = project.name.split('-')[1]
        val bindingName = "chibi-$engine-binding"
        val binding = rootProject.layout.projectDirectory.dir(bindingName)
        val generatedJni = layout.buildDirectory.dir("generated/chibi/jniLibs")
        val androidComponents = extensions.getByType<LibraryAndroidComponentsExtension>()
        val sdk = androidComponents.sdkComponents.sdkDirectory
        val ndkRelease = "28.2.13676358"
        val minAndroidApi = 24
        val abis = listOf("arm64-v8a", "x86_64")
        val generateKotlinBindings = generateBindings(engine)
        val fetchModels = downloadModels(engine, layout.projectDirectory.file("models.json"))

        val buildRust by tasks.registering(GenerateWithExec::class) {
            dependsOn(installNdk)
            inputs.files(bindingSources(engine))
            inputs.property("ndkVersion", ndkRelease)
            inputs.property("androidApi", minAndroidApi)
            inputs.property("abis", abis)
            outputDirectory.set(generatedJni)
            workingDir(binding)
            val abiArgs = abis.flatMap { listOf("-t", it) }
            jniLibrary.set("lib${bindingName.replace('-', '_')}.so")
            val ndkBin = installNdk.get().outputs.files.singleFile.parent
            environment("PATH", ndkBin + File.pathSeparator + System.getenv("PATH"))
            commandLine(listOf("cargo", "ndk") +
                abiArgs + listOf("--platform", minAndroidApi, "-o", generatedJni.get().asFile, "build", "--release", "--locked"))
            environment("ANDROID_NDK_HOME", sdk.get().dir("ndk/$ndkRelease").asFile.absolutePath)
        }

        extensions.configure<LibraryExtension> {
            namespace = "io.github.zhuolabs.chibi.$engine"
            compileSdk = 36
            ndkVersion = ndkRelease
            defaultConfig {
                minSdk = minAndroidApi
                ndk.abiFilters += abis
                consumerProguardFiles("consumer-rules.pro")
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            publishing.singleVariant("release") { withSourcesJar() }
        }
        androidComponents.onVariants { variant ->
            variant.sources.kotlin?.addGeneratedSourceDirectory(generateKotlinBindings, GenerateWithExec::outputDirectory)
            variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRust, GenerateWithExec::outputDirectory)
            variant.sources.assets?.addGeneratedSourceDirectory(fetchModels, DownloadAssets::outputDirectory)
        }

        extensions.configure<PublishingExtension> {
            publications {
                register<MavenPublication>("release") {
                    groupId = "io.github.zhuolabs"
                    artifactId = project.name
                    version = providers.gradleProperty("chibiVersion").getOrElse("0.1.0-SNAPSHOT")
                    afterEvaluate { from(components["release"]) }
                    pom {
                        name = "Chibi ${engine.uppercase()} for Android"
                        description = "Offline Japanese speech ${if (engine == "tts") "synthesis" else "recognition"} for Android"
                        url = "https://github.com/zhuolabs/chibi-runtime-android"
                        licenses {
                            license {
                                name = "Apache License, Version 2.0"
                                url = "https://www.apache.org/licenses/LICENSE-2.0"
                            }
                        }
                        scm { url = "https://github.com/zhuolabs/chibi-runtime-android" }
                    }
                }
            }
            repositories {
                maven {
                    name = "staging"
                    url = URI(layout.buildDirectory.dir("maven").get().asFile.toURI().toString())
                }
            }
        }
    }
}
