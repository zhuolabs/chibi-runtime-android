package buildlogic

import groovy.json.JsonOutput
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Native builds depend on the host Rust toolchain and Android NDK.")
abstract class PackBoltFfi : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @get:Internal
    abstract val crateDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val crateInputs: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val executable: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val ndkProperties: RegularFileProperty

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Input
    abstract val architectures: ListProperty<String>

    @get:Input
    abstract val kotlinPackage: Property<String>

    @get:OutputDirectory
    abstract val kotlinOutput: DirectoryProperty

    @get:OutputDirectory
    abstract val jniOutput: DirectoryProperty

    @TaskAction
    fun pack() {
        val kotlinDir = kotlinOutput.get().asFile
        val jniDir = jniOutput.get().asFile
        val headerDir = temporaryDir.resolve("include")
        fileSystem.delete { delete(kotlinDir, jniDir, headerDir) }

        val overlay = temporaryDir.resolve("boltffi.gradle.toml")
        overlay.writeText(buildString {
            appendLine("[targets.android]")
            appendLine("min_sdk = ${minSdk.get()}")
            if (architectures.get().isNotEmpty()) {
                appendLine("architectures = ${JsonOutput.toJson(architectures.get())}")
            }
            appendLine("[targets.android.kotlin]")
            appendLine("package = ${JsonOutput.toJson(kotlinPackage.get())}")
            appendLine("output = ${JsonOutput.toJson(kotlinDir.invariantSeparatorsPath)}")
            appendLine("[targets.android.pack]")
            appendLine("output = ${JsonOutput.toJson(jniDir.invariantSeparatorsPath)}")
            appendLine("[targets.android.header]")
            appendLine("output = ${JsonOutput.toJson(headerDir.invariantSeparatorsPath)}")
        })

        val boltFfi = executable.get().asFile
        execOperations.exec {
            workingDir(crateDirectory.get().asFile)
            environment("ANDROID_NDK_HOME", ndkProperties.get().asFile.parentFile.absolutePath)
            commandLine(
                boltFfi, "pack", "--deny-skipped", "android", "--release", "--skip-desktop",
                "--overlay", overlay.absolutePath,
            )
        }
    }
}
