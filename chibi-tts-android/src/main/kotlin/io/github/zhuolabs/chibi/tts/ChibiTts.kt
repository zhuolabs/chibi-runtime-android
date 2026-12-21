package io.github.zhuolabs.chibi.tts

import android.content.Context
import io.github.zhuolabs.chibi.tts.internal.Speaker
import io.github.zhuolabs.chibi.tts.internal.SynthesisException

/** Offline Japanese text-to-speech. Load and synthesize on a worker thread. */
class ChibiTts private constructor(private val speaker: Speaker) {
    /** Mono audio with signed 16-bit little-endian PCM samples. */
    data class Audio(val pcm16: ByteArray, val sampleRate: Int)

    /** Synthesizes up to 2,000 characters using the bundled voice. */
    fun synthesize(text: String): Audio = try {
        val audio = speaker.synthesize(text)
        Audio(audio.pcm16, audio.sampleRate.toInt())
    } catch (error: SynthesisException.Failed) {
        throw IllegalArgumentException(error.reason, error)
    }

    companion object {
        /** Loads the models and pronunciation dictionary bundled with the library. */
        fun load(): ChibiTts {
            val loader = requireNotNull(ChibiTts::class.java.classLoader)
            fun resource(name: String) = checkNotNull(loader.getResourceAsStream("chibi/tts/$name")) {
                "Missing Chibi TTS resource: $name"
            }
            fun model(name: String) = resource(name).use { it.readBytes() }
            val dictionary = resource("words.tsv").bufferedReader(Charsets.UTF_8).use { it.readText() }
            return try {
                ChibiTts(Speaker(model("chibi-tts-int4.gguf"), model("chibi-yomi-int4.gguf"), dictionary))
            } catch (error: SynthesisException.Failed) {
                throw IllegalStateException(error.reason, error)
            }
        }

        @Deprecated("Use load()", ReplaceWith("load()"))
        fun load(@Suppress("UNUSED_PARAMETER") context: Context): ChibiTts = load()
    }
}
