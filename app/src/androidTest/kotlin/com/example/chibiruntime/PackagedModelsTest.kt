package com.example.chibiruntime

import io.github.zhuolabs.chibi.asr.ChibiAsr
import io.github.zhuolabs.chibi.tts.ChibiTts
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagedModelsTest {
    @Test
    fun loadsBothModelsWithoutContext() {
        assertTrue(ChibiTts.load().synthesize("こんにちは。").pcm16.isNotEmpty())
        val silence = ByteArray(2 * ChibiAsr.SAMPLE_RATE)
        assertTrue(ChibiAsr.load().recognize(silence).text.isBlank())
    }
}
