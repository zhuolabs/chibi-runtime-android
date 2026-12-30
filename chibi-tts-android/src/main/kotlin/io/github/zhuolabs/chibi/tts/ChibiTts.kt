package io.github.zhuolabs.chibi.tts

import io.github.zhuolabs.chibi.tts.ffi.Pronunciation as NativePronunciation
import io.github.zhuolabs.chibi.tts.ffi.Speaker
import io.github.zhuolabs.chibi.tts.ffi.SynthesisError

/** Offline Japanese text-to-speech. Load and synthesize on a worker thread. */
@OptIn(kotlin.ExperimentalUnsignedTypes::class)
class ChibiTts private constructor(private val speaker: Speaker) : AutoCloseable {
    /** Mono audio with signed 16-bit little-endian PCM samples. */
    data class Audio(val pcm16: ByteArray, val sampleRate: Int)

    /** Katakana reading, optionally with an apostrophe after the accented mora (フカ'ツ). */
    data class Pronunciation(val word: String, val reading: String)

    /** A predicted symbol-duration list for one utterance. */
    data class Timing(val sentence: String, val symbols: List<String>, val frames: List<Long>)

    /** Synchronous duration adjustment; return one nonnegative frame count per symbol. */
    fun interface TimingCallback {
        fun adjust(timing: Timing): List<Long>
    }

    private var closed = false
    private var timingCallbackActive = false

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

    /**
     * Synthesizes up to 2,000 characters.
     *
     * [speed] is 0.25 to 4.0, where 1.0 is normal speed.
     * [timing] is called synchronously for each utterance after duration prediction.
     * Return one frame count per symbol (or the original frames to preserve timing).
     * Do not call methods on this instance from the callback.
     */
    @JvmOverloads
    @Synchronized
    fun synthesize(
        text: String,
        voice: String? = null,
        speed: Float = 1.0f,
        words: List<Pronunciation> = emptyList(),
        timing: TimingCallback? = null,
    ): Audio {
        ensureOpen()
        validateSpeed(speed)
        val pronunciations = words.map { NativePronunciation(it.word, it.reading) }
        var callbackFailure: Throwable? = null
        return try {
            val audio = if (timing == null) {
                speaker.synthesizeWithOptions(text, voice, speed, pronunciations)
            } else {
                speaker.synthesizeWithTiming(text, voice, speed, pronunciations) { predicted ->
                    timingCallbackActive = true
                    try {
                        val input = Timing(
                            predicted.sentence,
                            predicted.symbols.toList(),
                            predicted.frames.map { it.toLong() },
                        )
                        val frames = timing.adjust(input)
                        require(frames.size == predicted.frames.size) {
                            "A timing callback must return one frame count per symbol"
                        }
                        require(frames.all { it in 0L..UInt.MAX_VALUE.toLong() }) {
                            "Frame counts must be non-negative and fit in an unsigned 32-bit integer"
                        }
                        ULongArray(frames.size) { frames[it].toULong() }
                    } catch (error: Throwable) {
                        // Never let a user exception cross the native callback boundary.
                        callbackFailure = error
                        ULongArray(0)
                    } finally {
                        timingCallbackActive = false
                    }
                }
            }
            callbackFailure?.let { throw it }
            Audio(audio.pcm16, audio.sampleRate.toInt())
        } catch (error: SynthesisError.Failed) {
            callbackFailure?.let { throw it }
            throw IllegalArgumentException(error.reason, error)
        }
    }

    @Synchronized
    override fun close() {
        check(!timingCallbackActive) { "ChibiTts cannot be closed from a timing callback" }
        if (!closed) {
            closed = true
            speaker.close()
        }
    }

    private fun ensureOpen() {
        check(!closed) { "ChibiTts is closed" }
        check(!timingCallbackActive) { "ChibiTts cannot be re-entered from a timing callback" }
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
