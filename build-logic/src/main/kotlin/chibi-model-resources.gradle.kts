import buildlogic.ChibiModelsExtension
import buildlogic.DownloadModelResources
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import groovy.json.JsonSlurper

val modelSettings = extensions.create<ChibiModelsExtension>("chibiModels").apply {
    manifest.convention(layout.projectDirectory.file("models.json"))
}

pluginManager.withPlugin("com.android.library") {
    val modelManifest = providers.fileContents(modelSettings.manifest).asText
    val fetchModels by tasks.registering(DownloadModelResources::class) {
        models.set(modelManifest.map { contents ->
            (JsonSlurper().parseText(contents) as List<*>).map { entry ->
                val model = entry as Map<*, *>
                "https://huggingface.co/${model["repository"]}/resolve/" +
                    "${model["revision"]}/${model["path"]} ${model["sha256"]}"
            }
        })
        resourcePath.set(modelSettings.resourcePath)
        outputDirectory.set(layout.buildDirectory.dir("generated/chibi/resources"))
    }

    extensions.getByType<LibraryAndroidComponentsExtension>().onVariants { variant ->
        variant.sources.resources?.addGeneratedSourceDirectory(fetchModels, DownloadModelResources::outputDirectory)
    }
}
