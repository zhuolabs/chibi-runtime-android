package buildlogic

import org.gradle.api.provider.Property

abstract class AndroidMavenExtension {
    abstract val name: Property<String>
    abstract val description: Property<String>
    abstract val repositoryUrl: Property<String>
    abstract val licenseName: Property<String>
    abstract val licenseUrl: Property<String>
}
