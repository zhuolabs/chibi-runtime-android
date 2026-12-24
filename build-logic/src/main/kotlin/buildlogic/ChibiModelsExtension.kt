package buildlogic

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property

abstract class ChibiModelsExtension {
    abstract val manifest: RegularFileProperty
    abstract val resourcePath: Property<String>
}
