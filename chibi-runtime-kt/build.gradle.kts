import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

abstract class GenerateWithExec : Exec() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val jniLibrary: Property<String>

    @TaskAction
    override fun exec() {
        val output = outputDirectory.get().asFile
        output.deleteRecursively()
        super.exec()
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

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun download() {
        val output = outputDirectory.get().dir("chibi").asFile.apply { mkdirs() }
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

val binding = rootProject.layout.projectDirectory.dir("chibi-runtime-binding")
val tools = layout.buildDirectory.dir("cargo-tools")
val generatedKotlin = layout.buildDirectory.dir("generated/chibi/kotlin")
val generatedJni = layout.buildDirectory.dir("generated/chibi/jniLibs")
val generatedAssets = layout.buildDirectory.dir("generated/chibi/assets")
val sdk = androidComponents.sdkComponents.sdkDirectory
val windows = System.getProperty("os.name").startsWith("Windows")
val ndkRelease = "28.2.13676358"
val minAndroidApi = 24
val abis = listOf("arm64-v8a", "x86_64")
val rustSources = fileTree(binding) {
    include("Cargo.toml", "Cargo.lock", "uniffi.toml", "build.rs", "src/**")
}

fun cargoTool(crate: String, version: String) = tasks.register<Exec>("install-$crate") {
    inputs.property("version", version)
    outputs.file(tools.map { it.file("bin/$crate" + if (windows) ".exe" else "") })
    commandLine("cargo", "install", crate, "--version", version, "--locked", "--root", tools.get().asFile)
}

val installBindgen = cargoTool("uniffi-bindgen-kotlin-jni", "0.33.0")
val installNdk = cargoTool("cargo-ndk", "4.1.2")

val generateKotlinBindings by tasks.registering(GenerateWithExec::class) {
    dependsOn(installBindgen)
    inputs.files(rustSources)
    outputDirectory.set(generatedKotlin)
    workingDir(binding)
    commandLine(installBindgen.map { it.outputs.files.singleFile }.get(),
        "bindings", "src:chibi-runtime-binding", generatedKotlin.get().asFile)
}

val buildRust by tasks.registering(GenerateWithExec::class) {
    dependsOn(installNdk)
    inputs.files(rustSources)
    inputs.property("ndkVersion", ndkRelease)
    inputs.property("androidApi", minAndroidApi)
    inputs.property("abis", abis)
    outputDirectory.set(generatedJni)
    workingDir(binding)
    val abiArgs = abis.flatMap { listOf("-t", it) }
    jniLibrary.set("libchibi_runtime_binding.so")
    val ndkBin = installNdk.get().outputs.files.singleFile.parent
    environment("PATH", ndkBin + File.pathSeparator + System.getenv("PATH"))
    commandLine(listOf("cargo", "ndk") +
        abiArgs + listOf("--platform", minAndroidApi, "-o", generatedJni.get().asFile, "build", "--release", "--locked"))
    environment("ANDROID_NDK_HOME", sdk.get().dir("ndk/$ndkRelease").asFile.absolutePath)
}

data class ModelFile(val repo: String, val revision: String, val path: String, val hash: String)
val ttsRevision = "f1d97065f3bd87586e2af41aef24e9acc8569c95"
val yomiRevision = "d76d99c3c193db5bdd3086cb1723e80fb70749fd"
val modelFiles = listOf(
    ModelFile("chibi-tts", ttsRevision, "chibi-runtime/chibi-tts-int4.gguf", "1679d028b8a70e3fe5838b1b96be94ec3f97dd375dfd7122b038b9cdd1004fe2"),
    ModelFile("chibi-yomi", yomiRevision, "chibi-runtime/chibi-yomi-int4.gguf", "a3257c28c7c8666c9918bcd59e9865098d94382af58bb515198816bade85a873"),
    ModelFile("chibi-yomi", yomiRevision, "words.tsv", "81fe65501b38d1428b8b23b721163d4cd80a2add9789f30fa1b66f799c0e5c3e"),
)
val fetchModels by tasks.registering(DownloadAssets::class) {
    models.set(modelFiles.map { model ->
        "https://huggingface.co/simulacra-inc/${model.repo}/resolve/${model.revision}/${model.path} ${model.hash}"
    })
    outputDirectory.set(generatedAssets)
}

android {
    namespace = "io.github.zhuolabs.chibi"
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
kotlin {
    jvmToolchain(17)
}
androidComponents.onVariants { variant ->
    variant.sources.kotlin?.addGeneratedSourceDirectory(generateKotlinBindings, GenerateWithExec::outputDirectory)
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRust, GenerateWithExec::outputDirectory)
    variant.sources.assets?.addGeneratedSourceDirectory(fetchModels, DownloadAssets::outputDirectory)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "io.github.zhuolabs"
            artifactId = "chibi-runtime-kt"
            version = providers.gradleProperty("chibiVersion").getOrElse("0.1.0-SNAPSHOT")
            afterEvaluate { from(components["release"]) }
            pom {
                name = "Chibi Runtime for Android"
                description = "Offline Japanese speech synthesis for Android"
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
