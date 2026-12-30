package io.github.zhuolabs.chibi.tts

import io.github.zhuolabs.chibi.tts.ffi.Pronunciation as NativePronunciation
import io.github.zhuolabs.chibi.tts.ffi.Speaker
import io.github.zhuolabs.chibi.tts.ffi.SynthesisError

/** Offline Japanese text-to-speech. Load and synthesize on a worker thread. */
class ChibiTts private constructor(private val speaker: Speaker) : AutoCloseable {
    private val inTimingCallback = ThreadLocal<Boolean>()

    /** Mono audio with signed 16-bit little-endian PCM samples. */
    data class Audio(val pcm16: ByteArray, val sampleRate: Int)

    /** Katakana reading, optionally with an apostrophe after the accented mora (フカ'ツ). */
    data class Pronunciation(val word: String, val reading: String)

    /** Adjusts the model's predicted frame counts once for each generated text chunk. */
    fun interface TimingCallback {
        fun adjustFrameCounts(predicted: IntArray): IntArray
    }

    private fun checkNotInTimingCallback() {
        check(inTimingCallback.get() != true) {
            "A timing callback must not re-enter its ChibiTts instance"
        }
    }

    /** Adds or replaces a reading for subsequent synthesis on this instance. */
    @Synchronized
    fun addWord(word: String, reading: String) {
        checkNotInTimingCallback()
        try {
            speaker.addWord(word, reading)
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /** Adds a chibi-yomi-words TSV dictionary, replacing matching entries. */
    @Synchronized
    fun addDictionary(tsv: String) {
        checkNotInTimingCallback()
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
            checkNotInTimingCallback()
            return speaker.voices()
        }

    /** Samples per timing frame in the model's output. */
    @get:Synchronized
    val frameHopSamples: Int
        get() {
            checkNotInTimingCallback()
            return speaker.hopSamples().toInt()
        }

    /** Synthesizes up to 2,000 characters using the model's default voice. */
    fun synthesize(text: String): Audio = synthesize(text, null)

    /** Synthesizes up to 2,000 characters with a name from [voices], or the default if null. */
    fun synthesize(text: String, voice: String?): Audio = synthesize(text, voice, emptyList())

    /** Overrides readings for this utterance only; the instance dictionary is unchanged. */
    @Synchronized
    fun synthesize(text: String, voice: String? = null, words: List<Pronunciation>): Audio {
        checkNotInTimingCallback()
        return try {
            val audio = speaker.synthesizeWithWords(text, voice, words.map { NativePronunciation(it.word, it.reading) })
            Audio(audio.pcm16, audio.sampleRate.toInt())
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    /**
     * Applies per-token frame counts; callbacks run synchronously on the synthesis thread
     * for each generated text chunk. Long sentences may be split at the model token limit.
     * Return one non-negative count per token. The total must fit the model's frame limit.
     * Do not call this instance, or wait for another thread to call it, from the callback.
     */
    @Synchronized
    fun synthesizeWithTiming(text: String, timing: TimingCallback): Audio =
        synthesizeWithTiming(text, null, emptyList(), timing)

    /** Applies per-token frame counts using the selected voice and the instance dictionary. */
    @Synchronized
    fun synthesizeWithTiming(text: String, voice: String?, timing: TimingCallback): Audio =
        synthesizeWithTiming(text, voice, emptyList(), timing)

    /** Applies per-token frame counts and utterance-only readings for each generated text chunk. */
    @Synchronized
    fun synthesizeWithTiming(
        text: String,
        voice: String?,
        words: List<Pronunciation>,
        timing: TimingCallback,
    ): Audio {
        checkNotInTimingCallback()
        return try {
            val audio = speaker.synthesizeWithTiming(
                text,
                voice,
                words.map { NativePronunciation(it.word, it.reading) },
            ) { predicted ->
                inTimingCallback.set(true)
                try {
                    timing.adjustFrameCounts(predicted)
                } finally {
                    inTimingCallback.remove()
                }
            }
            Audio(audio.pcm16, audio.sampleRate.toInt())
        } catch (error: SynthesisError.Failed) {
            throw IllegalArgumentException(error.reason, error)
        }
    }

    @Synchronized
    override fun close() {
        checkNotInTimingCallback()
        speaker.close()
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
