package com.example.chibiruntime

import io.github.zhuolabs.chibi.asr.ChibiAsr
import io.github.zhuolabs.chibi.tts.ChibiTts
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagedModelsTest {
    @Test
    fun loadsBothModelsWithoutContext() {
        ChibiTts.load().use {
            assertTrue(it.frameHopSamples > 0)
            val audio = it.synthesize("こんにちは。")
            assertTrue(audio.pcm16.isNotEmpty())
            assertTrue(
                audio.pcm16.contentEquals(
                    it.synthesizeWithTiming("こんにちは。", ChibiTts.TimingCallback { predicted -> predicted }).pcm16,
                ),
            )
            assertThrows(IllegalArgumentException::class.java) { it.synthesize("。") }
            assertThrows(IllegalArgumentException::class.java) {
                it.synthesizeWithTiming("こんにちは。", ChibiTts.TimingCallback { IntArray(0) })
            }
            assertThrows(IllegalArgumentException::class.java) {
                it.synthesizeWithTiming("こんにちは。", ChibiTts.TimingCallback { predicted ->
                    IntArray(predicted.size) { -1 }
                })
            }
            assertThrows(RuntimeException::class.java) {
                it.synthesizeWithTiming("こんにちは。", ChibiTts.TimingCallback { predicted ->
                    it.synthesize("再入呼び出し。")
                    predicted
                })
            }
        }
        val silence = ByteArray(2 * ChibiAsr.SAMPLE_RATE)
        ChibiAsr.load().use {
            assertTrue(it.recognize(silence).text.isBlank())
            assertThrows(IllegalArgumentException::class.java) { it.recognize(byteArrayOf(0)) }
        }
    }
}
