import buildlogic.AndroidMavenExtension
import com.android.build.api.dsl.LibraryExtension

plugins {
    `maven-publish`
}

val metadata = extensions.create<AndroidMavenExtension>("androidMaven")

pluginManager.withPlugin("com.android.library") {
    extensions.configure<LibraryExtension> {
        publishing.singleVariant("release") { withSourcesJar() }
    }

    val release = publishing.publications.register<MavenPublication>("release") {
        pom {
            name.set(metadata.name)
            description.set(metadata.description)
            url.set(metadata.repositoryUrl)
            scm { url.set(metadata.repositoryUrl) }
            licenses {
                license {
                    name.set(metadata.licenseName)
                    url.set(metadata.licenseUrl)
                }
            }
        }
    }

    components.matching { it.name == "release" }.all {
        val component = this
        release.configure {
            from(component)
        }
    }

    publishing.repositories.maven {
        name = "staging"
        url = layout.buildDirectory.dir("maven").get().asFile.toURI()
    }
}
