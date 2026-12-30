package io.github.zhuolabs.chibi.tts

import io.github.zhuolabs.chibi.tts.ffi.Pronunciation as NativePronunciation
import io.github.zhuolabs.chibi.tts.ffi.Speaker
import io.github.zhuolabs.chibi.tts.ffi.SynthesisError
import io.github.zhuolabs.chibi.tts.ffi.Timing as NativeTiming

/** Offline Japanese text-to-speech. Load and synthesize on a worker thread. */
@OptIn(kotlin.ExperimentalUnsignedTypes::class)
class ChibiTts private constructor(private val speaker: Speaker) : AutoCloseable {
    /** Mono audio with signed 16-bit little-endian PCM samples. */
    data class Audio(val pcm16: ByteArray, val sampleRate: Int)

    /** Katakana reading, optionally with an apostrophe after the accented mora (フカ'ツ). */
    data class Pronunciation(val word: String, val reading: String)

    /** A predicted symbol-duration list for one utterance. */
    data class Timing(val sentence: String, val symbols: List<String>, val frames: List<Long>)

    private var closed = false

    /** Milliseconds represented by one model frame. */
    @get:Synchronized
    val frameMs: Double
        get() {
            ensureOpen()
            return speaker.frameMs()
        }

    /** Adds or replaces a reading for subsequent synthesis on this instance. */
    @Synchronized
    fun addWord(word: String, reading: String) {
        ensureOpen()
        try {
            speaker.addWord(word, reading)
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /** Adds a chibi-yomi-words TSV dictionary, replacing matching entries. */
    @Synchronized
    fun addDictionary(tsv: String) {
        ensureOpen()
        try {
            speaker.addDictionary(tsv)
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /** Voice names supplied by the bundled model, with the default first. */
    @get:Synchronized
    val voices: List<String>
        get() {
            ensureOpen()
            return speaker.voices()
        }

    /** Returns predicted frame durations for each split utterance at [speed]. */
    @Synchronized
    fun timings(
        text: String,
        voice: String? = null,
        speed: Float = 1.0f,
        words: List<Pronunciation> = emptyList(),
    ): List<Timing> {
        ensureOpen()
        validateSpeed(speed)
        return try {
            speaker.timings(
                text,
                voice,
                speed,
                words.map { NativePronunciation(it.word, it.reading) },
            ).map { timing ->
                Timing(
                    timing.sentence,
                    timing.symbols,
                    timing.frames.map { it.toLong() },
                )
            }
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /**
     * Synthesizes up to 2,000 characters.
     *
     * [speed] is 0.25 to 4.0, where 1.0 is normal speed.
     * [timings] contains frame counts obtained from [timings] and optionally changed by the app.
     */
    @JvmOverloads
    @Synchronized
    fun synthesize(
        text: String,
        voice: String? = null,
        speed: Float = 1.0f,
        words: List<Pronunciation> = emptyList(),
        timings: List<Timing> = emptyList(),
    ): Audio {
        ensureOpen()
        validateSpeed(speed)
        timings.forEach { timing ->
            require(timing.frames.size == timing.symbols.size) {
                "A timing override must contain one frame count per symbol"
            }
            require(timing.frames.all { it >= 0 }) {
                "Frame counts must be non-negative whole numbers"
            }
            require(timing.frames.all { it <= UInt.MAX_VALUE.toLong() }) {
                "Frame counts must fit in an unsigned 32-bit integer"
            }
        }
        return try {
            val audio = speaker.synthesizeWithOptions(
                text,
                voice,
                speed,
                words.map { NativePronunciation(it.word, it.reading) },
                timings.map { timing ->
                    NativeTiming(
                        timing.sentence,
                        timing.symbols,
                        UIntArray(timing.frames.size) { index -> timing.frames[index].toUInt() },
                    )
                },
            )
            Audio(audio.pcm16, audio.sampleRate.toInt())
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            speaker.close()
        }
    }

    private fun ensureOpen() {
        check(!closed) { "ChibiTts is closed" }
    }

    private fun validateSpeed(speed: Float) {
        require(speed.isFinite() && speed in 0.25f..4.0f) {
            "Speed must be between 0.25 and 4"
        }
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
            } catch (error: SynthesisError.Failed) {
                throw IllegalStateException(error.reason, error)
            }
        }
    }
}
