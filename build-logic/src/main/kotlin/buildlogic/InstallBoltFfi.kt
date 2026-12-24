package buildlogic

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Cargo builds an executable for the current host.")
abstract class InstallBoltFfi : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:Input
    abstract val cliVersion: Property<String>

    @get:Internal
    abstract val installDirectory: DirectoryProperty

    @get:OutputFile
    abstract val executable: RegularFileProperty

    @TaskAction
    fun install() {
        execOperations.exec {
            commandLine(
                "cargo", "install", "boltffi_cli", "--version", "=${cliVersion.get()}",
                "--locked", "--root", installDirectory.get().asFile,
            )
        }
    }
}
