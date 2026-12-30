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
            assertTrue(it.synthesize("こんにちは。").pcm16.isNotEmpty())
            assertTrue(it.frameMs > 0.0)
            assertTrue(it.synthesize("こんにちは。", speed = 1.25f).pcm16.isNotEmpty())
            assertThrows(IllegalArgumentException::class.java) { it.synthesize("こんにちは。", speed = 0.0f) }
            val timings = it.timings("ああ。")
            assertTrue(timings.isNotEmpty())
            assertTrue(timings.all { timing -> timing.frames.size == timing.symbols.size })
            assertTrue(it.synthesize("ああ。", timings = timings).pcm16.isNotEmpty())
            assertThrows(IllegalArgumentException::class.java) { it.synthesize("。") }
        }
        val silence = ByteArray(2 * ChibiAsr.SAMPLE_RATE)
        ChibiAsr.load().use {
            assertTrue(it.recognize(silence).text.isBlank())
            assertThrows(IllegalArgumentException::class.java) { it.recognize(byteArrayOf(0)) }
        }
    }

    @Test
    fun closedInstancesRejectFurtherUse() {
        val tts = ChibiTts.load()
        tts.close()
        tts.close()
        assertThrows(IllegalStateException::class.java) { tts.synthesize("こんにちは。") }

        val asr = ChibiAsr.load()
        asr.close()
        asr.close()
        assertThrows(IllegalStateException::class.java) { asr.recognize(ByteArray(2 * ChibiAsr.SAMPLE_RATE)) }
    }
}
