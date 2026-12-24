package buildlogic

import com.android.build.api.variant.LibraryAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register

abstract class BoltFfiAndroidExtension {
    abstract val crateDirectory: DirectoryProperty
    abstract val cliVersion: Property<String>
    abstract val kotlinPackage: Property<String>
}

class BoltFfiAndroidPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        val settings = extensions.create<BoltFfiAndroidExtension>("boltFfiAndroid")
        val cargoManifest = settings.crateDirectory.file("Cargo.toml")
        settings.cliVersion.convention(providers.fileContents(cargoManifest).asText.map { manifest ->
            checkNotNull(exactDependency.find(manifest)) {
                "Pin boltffi to an exact version in ${cargoManifest.get().asFile}, or set boltFfiAndroid.cliVersion."
            }.groupValues[1]
        })

        pluginManager.withPlugin("com.android.library") {
            val android = extensions.getByType<LibraryAndroidComponentsExtension>()
            val pack = tasks.register<PackBoltFfi>("packBoltFfi") {
                group = "build"
                description = "Generate Kotlin bindings and build Android JNI libraries with BoltFFI."
                crateDirectory.set(settings.crateDirectory)
                crateInputs.from(settings.crateDirectory.map {
                    it.asFileTree.matching { exclude("target/**", ".git/**") }
                })
                ndkProperties.set(android.sdkComponents.ndkDirectory.map { it.file("source.properties") })
                kotlinOutput.set(layout.buildDirectory.dir("generated/chibi/boltffi/kotlin"))
                jniOutput.set(layout.buildDirectory.dir("generated/chibi/boltffi/jniLibs"))
            }

            android.finalizeDsl { library ->
                val namespace = checkNotNull(library.namespace) { "Set android.namespace for BoltFFI." }
                settings.kotlinPackage.convention("$namespace.ffi")
                val apiLevel = checkNotNull(library.defaultConfig.minSdk) {
                    "Set android.defaultConfig.minSdk for BoltFFI."
                }
                val targetArchitectures = library.defaultConfig.ndk.abiFilters.sorted().map { abi ->
                    requireNotNull(boltFfiArchitectures[abi]) { "BoltFFI does not support Android ABI '$abi'." }
                }
                val cliVersion = settings.cliVersion.get()
                require(versionPattern.matches(cliVersion)) { "Invalid BoltFFI CLI version '$cliVersion'." }
                val install = rootProject.installBoltFfi(cliVersion)
                pack.configure {
                    executable.set(install.flatMap { it.executable })
                    minSdk.set(apiLevel)
                    architectures.set(targetArchitectures)
                    kotlinPackage.set(settings.kotlinPackage)
                }
            }

            android.onVariants { variant ->
                variant.sources.kotlin?.addGeneratedSourceDirectory(pack, PackBoltFfi::kotlinOutput)
                variant.sources.jniLibs?.addGeneratedSourceDirectory(pack, PackBoltFfi::jniOutput)
            }
        }
    }

    private fun Project.installBoltFfi(version: String): TaskProvider<InstallBoltFfi> {
        val name = "installBoltFfi-$version"
        if (name in tasks.names) {
            return tasks.named<InstallBoltFfi>(name)
        }

        return tasks.register<InstallBoltFfi>(name) {
            cliVersion.set(version)
            installDirectory.set(layout.buildDirectory.dir("cargo-tools/boltffi/$version"))
            val executableName = if (System.getProperty("os.name").startsWith("Windows")) "boltffi.exe" else "boltffi"
            executable.set(installDirectory.file("bin/$executableName"))
        }
    }

    private companion object {
        val exactDependency = Regex("""(?m)^boltffi[ \t]*=[ \t]*"=([^"]+)"[ \t]*(?:#.*)?$""")
        val versionPattern = Regex("""\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?""")
        val boltFfiArchitectures = mapOf(
            "arm64-v8a" to "arm64",
            "armeabi-v7a" to "armv7",
            "x86" to "x86",
            "x86_64" to "x86_64",
        )
    }
}
