import groovy.json.JsonOutput
import groovy.json.JsonSlurper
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
}

abstract class PackBoltFfi : Exec() {
    @get:OutputDirectory
    abstract val kotlinOutput: DirectoryProperty

    @get:OutputDirectory
    abstract val jniOutput: DirectoryProperty

    @TaskAction
    override fun exec() {
        val overlay = temporaryDir.resolve("boltffi.gradle.toml")
        val kotlinPath = JsonOutput.toJson(kotlinOutput.get().asFile.invariantSeparatorsPath)
        val jniPath = JsonOutput.toJson(jniOutput.get().asFile.invariantSeparatorsPath)
        val headerPath = JsonOutput.toJson(temporaryDir.resolve("include").invariantSeparatorsPath)
        overlay.writeText(
            """
            [targets.android.kotlin]
            output = $kotlinPath
            [targets.android.pack]
            output = $jniPath
            [targets.android.header]
            output = $headerPath
            """.trimIndent()
        )
        args("--overlay", overlay.absolutePath)
        super.exec()
    }
}

abstract class DownloadModelResources : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val models: ListProperty<String>

    @get:Input
    abstract val resourcePath: Property<String>

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun download() {
        val output = outputDirectory.get().dir(resourcePath.get()).asFile.apply { mkdirs() }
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

fun boltFfiVersion(engine: String) =
    providers.fileContents(layout.projectDirectory.file("chibi-$engine-binding/Cargo.toml")).asText.map { manifest ->
        checkNotNull(Regex("""(?m)^boltffi\s*=\s*"(=[^"]+)"[ \t]*(?:#.*)?$""").find(manifest)) {
            "Pin boltffi in chibi-$engine-binding/Cargo.toml"
        }.groupValues[1]
    }

val boltFfiVersion = boltFfiVersion("tts").zip(boltFfiVersion("asr")) { tts, asr ->
    check(tts == asr) { "TTS and ASR must use the same BoltFFI version" }
    tts
}
val boltFfiExecutable = cargoTools.map { it.file(if (windows) "bin/boltffi.exe" else "bin/boltffi") }
val installBoltFfi by tasks.registering(Exec::class) {
    inputs.property("version", boltFfiVersion)
    outputs.file(boltFfiExecutable)
    commandLine("cargo", "install", "boltffi_cli", "--version", boltFfiVersion.get(),
        "--locked", "--root", cargoTools.get().asFile)
}

fun Project.downloadModels(engine: String, manifest: RegularFile) =
    tasks.register<DownloadModelResources>("fetchModels") {
        val modelManifest = providers.fileContents(manifest).asText
        models.set(modelManifest.map { contents ->
            (JsonSlurper().parseText(contents) as List<*>).map { entry ->
                @Suppress("UNCHECKED_CAST")
                val model = entry as Map<String, *>
                "https://huggingface.co/${model.getValue("repository")}/resolve/" +
                    "${model.getValue("revision")}/${model.getValue("path")} ${model.getValue("sha256")}"
            }
        })
        resourcePath.set("chibi/$engine")
        outputDirectory.set(layout.buildDirectory.dir("generated/chibi/resources"))
    }

configure(listOf(project(":chibi-tts-android"), project(":chibi-asr-android"))) {
    pluginManager.withPlugin("maven-publish") {
        val engine = project.name.split('-')[1]
        val bindingName = "chibi-$engine-binding"
        val binding = rootProject.layout.projectDirectory.dir(bindingName)
        val androidComponents = extensions.getByType<LibraryAndroidComponentsExtension>()
        val sdk = androidComponents.sdkComponents.sdkDirectory
        val ndkRelease = "28.2.13676358"
        val minAndroidApi = 24
        val abis = listOf("arm64-v8a", "x86_64")
        val fetchModels = downloadModels(engine, layout.projectDirectory.file("models.json"))

        val packBoltFfi by tasks.registering(PackBoltFfi::class) {
            dependsOn(installBoltFfi)
            inputs.files(fileTree(binding) { include("Cargo.toml", "Cargo.lock", "boltffi.toml", "src/**") })
            inputs.file(boltFfiExecutable)
            inputs.property("ndkVersion", ndkRelease)
            kotlinOutput.set(layout.buildDirectory.dir("generated/chibi/boltffi/kotlin"))
            jniOutput.set(layout.buildDirectory.dir("generated/chibi/boltffi/jniLibs"))
            workingDir(binding)
            commandLine(boltFfiExecutable.get().asFile, "pack", "--deny-skipped", "android", "--release", "--skip-desktop")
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
            variant.sources.kotlin?.addGeneratedSourceDirectory(packBoltFfi, PackBoltFfi::kotlinOutput)
            variant.sources.jniLibs?.addGeneratedSourceDirectory(packBoltFfi, PackBoltFfi::jniOutput)
            variant.sources.resources?.addGeneratedSourceDirectory(fetchModels, DownloadModelResources::outputDirectory)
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
                    url = layout.buildDirectory.dir("maven").get().asFile.toURI()
                }
            }
        }
    }
}
