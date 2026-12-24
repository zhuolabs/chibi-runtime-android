package io.github.zhuolabs.chibi.tts

import io.github.zhuolabs.chibi.tts.ffi.Pronunciation as NativePronunciation
import io.github.zhuolabs.chibi.tts.ffi.Speaker
import io.github.zhuolabs.chibi.tts.ffi.SynthesisError

/** Offline Japanese text-to-speech. Load and synthesize on a worker thread. */
class ChibiTts private constructor(private val speaker: Speaker) : AutoCloseable {
    /** Mono audio with signed 16-bit little-endian PCM samples. */
    data class Audio(val pcm16: ByteArray, val sampleRate: Int)

    /** Katakana reading, optionally with an apostrophe after the accented mora (フカ'ツ). */
    data class Pronunciation(val word: String, val reading: String)

    /** Adds or replaces a reading for subsequent synthesis on this instance. */
    @Synchronized
    fun addWord(word: String, reading: String) {
        try {
            speaker.addWord(word, reading)
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /** Adds a chibi-yomi-words TSV dictionary, replacing matching entries. */
    @Synchronized
    fun addDictionary(tsv: String) {
        try {
            speaker.addDictionary(tsv)
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /** Voice names supplied by the bundled model, with the default first. */
    @get:Synchronized
    val voices: List<String> get() = speaker.voices()

    /** Synthesizes up to 2,000 characters using the model's default voice. */
    fun synthesize(text: String): Audio = synthesize(text, null)

    /** Synthesizes up to 2,000 characters with a name from [voices], or the default if null. */
    fun synthesize(text: String, voice: String?): Audio = synthesize(text, voice, emptyList())

    /** Overrides readings for this utterance only; the instance dictionary is unchanged. */
    @Synchronized
    fun synthesize(text: String, voice: String? = null, words: List<Pronunciation>): Audio = try {
        val audio = speaker.synthesizeWithWords(text, voice, words.map { NativePronunciation(it.word, it.reading) })
        Audio(audio.pcm16, audio.sampleRate.toInt())
    } catch (error: SynthesisError.Failed) {
        throw IllegalArgumentException(error.reason, error)
    }

    @Synchronized
    override fun close() = speaker.close()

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
            } catch (error: SynthesisError.Failed) {
                throw IllegalStateException(error.reason, error)
            }
        }
    }
}
