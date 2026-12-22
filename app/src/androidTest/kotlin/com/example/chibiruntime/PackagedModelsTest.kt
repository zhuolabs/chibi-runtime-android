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
            assertThrows(IllegalArgumentException::class.java) { it.synthesize("。") }
        }
        val silence = ByteArray(2 * ChibiAsr.SAMPLE_RATE)
        ChibiAsr.load().use {
            assertTrue(it.recognize(silence).text.isBlank())
            assertThrows(IllegalArgumentException::class.java) { it.recognize(byteArrayOf(0)) }
        }
    }
}
