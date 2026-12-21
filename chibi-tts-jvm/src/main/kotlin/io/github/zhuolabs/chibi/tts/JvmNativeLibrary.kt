package io.github.zhuolabs.chibi.tts

import java.nio.file.Files
import java.util.Locale

internal object JvmNativeLibrary {
    fun load() {
        val os = System.getProperty("os.name").lowercase(Locale.ROOT)
        val arch = when (val raw = System.getProperty("os.arch").lowercase(Locale.ROOT)) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "aarch64"
            else -> raw
        }
        val platform = when {
            os.startsWith("linux") -> "linux"
            os.startsWith("mac") || os.startsWith("darwin") -> "macos"
            os.startsWith("windows") -> "windows"
            else -> throw UnsatisfiedLinkError("Chibi TTS does not support $os/$arch")
        }
        val filename = System.mapLibraryName("chibi_tts_binding")
        val resource = "/chibi/tts/native/$platform-$arch/$filename"
        val bytes = JvmNativeLibrary::class.java.getResourceAsStream(resource)
            ?: throw UnsatisfiedLinkError("Chibi TTS JNI is missing for $platform/$arch ($resource)")
        bytes.use { native ->
            val directory = Files.createTempDirectory("chibi-tts-")
            val library = directory.resolve(filename)
            directory.toFile().deleteOnExit()
            library.toFile().deleteOnExit()
            Files.copy(native, library)
            System.load(library.toAbsolutePath().toString())
        }
    }
}
