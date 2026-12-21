package io.github.zhuolabs.chibi.asr

import io.github.zhuolabs.chibi.asr.internal.RecognitionException
import io.github.zhuolabs.chibi.asr.internal.Recognizer

/** Offline Japanese speech recognition. Load and recognize on a worker thread. */
class ChibiAsr private constructor(private val recognizer: Recognizer) {
    data class Result(val text: String, val kana: String)

    /** Recognizes up to 30 seconds of mono, 16 kHz, signed little-endian PCM16. */
    fun recognize(pcm16: ByteArray): Result = try {
        val result = recognizer.recognize(pcm16)
        Result(result.text, result.kana)
    } catch (error: RecognitionException.Failed) {
        throw IllegalArgumentException(error.reason, error)
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        fun load(): ChibiAsr {
            val weights = checkNotNull(ChibiAsr::class.java.getResourceAsStream("/chibi/asr/chibi-asr-int8.gguf")) {
                "Missing ASR model: chibi-asr-int8.gguf"
            }.use { it.readBytes() }
            return try {
                ChibiAsr(Recognizer(weights))
            } catch (error: RecognitionException.Failed) {
                throw IllegalStateException(error.reason, error)
            }
        }
    }
}
