package io.github.zhuolabs.chibi.asr

import io.github.zhuolabs.chibi.asr.ffi.RecognitionError
import io.github.zhuolabs.chibi.asr.ffi.Recognizer

/** Offline Japanese speech recognition. Load and recognize on a worker thread. */
class ChibiAsr private constructor(private val recognizer: Recognizer) : AutoCloseable {
    data class Result(val text: String, val kana: String)
    private var closed = false

    /** Recognizes up to 30 seconds of mono, 16 kHz, signed little-endian PCM16. */
    @Synchronized
    fun recognize(pcm16: ByteArray): Result {
        ensureOpen()
        return try {
        val result = recognizer.recognize(pcm16)
        Result(result.text, result.kana)
        } catch (error: RecognitionError.Failed) {
        throw IllegalArgumentException(error.reason, error)
        }
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            recognizer.close()
        }
    }

    private fun ensureOpen() {
        check(!closed) { "ChibiAsr is closed" }
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        /** Loads the recognition model bundled with the library. */
        fun load(): ChibiAsr {
            val loader = requireNotNull(ChibiAsr::class.java.classLoader)
            val path = "chibi/asr/chibi-asr-int8.gguf"
            val weights = checkNotNull(loader.getResourceAsStream(path)) {
                "Missing Chibi ASR resource: $path"
            }.use { it.readBytes() }
            return try {
                ChibiAsr(Recognizer(weights))
            } catch (error: RecognitionError.Failed) {
                throw IllegalStateException(error.reason, error)
            }
        }
    }
}
