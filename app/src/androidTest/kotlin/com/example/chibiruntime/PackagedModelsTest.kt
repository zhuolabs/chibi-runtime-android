package com.example.chibiruntime

import io.github.zhuolabs.chibi.asr.ChibiAsr
import io.github.zhuolabs.chibi.tts.ChibiTts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagedModelsTest {
    @Test
    fun loadsBothModelsWithoutContext() {
        ChibiTts.load().use {
            val default = it.synthesize("こんにちは。")
            assertTrue(default.pcm16.isNotEmpty())
            assertThrows(IllegalArgumentException::class.java) { it.synthesize("。") }

            var callbacks = 0
            val unchanged = it.synthesizeWithTiming("こんにちは。") { predicted ->
                callbacks++
                predicted
            }
            assertTrue(callbacks > 0)
            assertArrayEquals(default.pcm16, unchanged.pcm16)

            val adjusted = it.synthesizeWithTiming("こんにちは。") { predicted ->
                predicted.map { frames -> frames * 2 }
            }
            assertTrue(adjusted.pcm16.size > default.pcm16.size)

            assertThrows(IllegalArgumentException::class.java) {
                it.synthesizeWithTiming("こんにちは。") { emptyList() }
            }
            assertThrows(IllegalArgumentException::class.java) {
                it.synthesizeWithTiming("こんにちは。") { predicted -> predicted.map { -1L } }
            }

            var reentryRejected = false
            it.synthesizeWithTiming("こんにちは。") { predicted ->
                reentryRejected = runCatching { it.synthesize("こんにちは。") }
                    .exceptionOrNull() is IllegalArgumentException
                predicted
            }
            assertTrue(reentryRejected)

            var dictionaryUpdateAllowed = false
            it.synthesizeWithTiming("こんにちは。") { predicted ->
                dictionaryUpdateAllowed = runCatching { it.addWord("深津", "フカ'ツ") }
                    .isSuccess
                predicted
            }
            assertTrue(dictionaryUpdateAllowed)

            var closeRejected = false
            it.synthesizeWithTiming("こんにちは。") { predicted ->
                closeRejected = runCatching { it.close() }
                    .exceptionOrNull() is IllegalStateException
                predicted
            }
            assertTrue(closeRejected)
            assertTrue(it.voices.isNotEmpty())
        }
        val silence = ByteArray(2 * ChibiAsr.SAMPLE_RATE)
        ChibiAsr.load().use {
            assertTrue(it.recognize(silence).text.isBlank())
            assertThrows(IllegalArgumentException::class.java) { it.recognize(byteArrayOf(0)) }
        }
    }
}
