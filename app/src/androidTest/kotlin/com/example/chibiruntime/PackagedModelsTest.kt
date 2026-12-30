package com.example.chibiruntime

import io.github.zhuolabs.chibi.asr.ChibiAsr
import io.github.zhuolabs.chibi.tts.ChibiTts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
            val baseline = it.synthesize("ああ。", speed = 1.25f)
            var calls = 0
            val unchanged = it.synthesize("ああ。", speed = 1.25f) { timing ->
                calls++
                assertEquals("ああ。", timing.sentence)
                assertEquals(timing.symbols.size, timing.frames.size)
                timing.frames
            }
            assertEquals(1, calls)
            assertArrayEquals(baseline.pcm16, unchanged.pcm16)
            val adjusted = it.synthesize("ああ。", speed = 1.25f) { timing ->
                timing.frames.map { frames -> frames * 2 }
            }
            assertTrue(adjusted.pcm16.size > baseline.pcm16.size)
            calls = 0
            val repeated = it.synthesize("ああ。ああ。", speed = 1.25f) { timing ->
                calls++
                timing.frames.map { frames -> frames * calls }
            }
            assertEquals(2, calls)
            assertEquals(unchanged.pcm16.size + adjusted.pcm16.size, repeated.pcm16.size)
            assertThrows(IllegalArgumentException::class.java) {
                it.synthesize("ああ。") { emptyList() }
            }
            assertThrows(IllegalArgumentException::class.java) {
                it.synthesize("ああ。") { timing -> timing.frames.map { -1L } }
            }
            assertThrows(IllegalArgumentException::class.java) {
                it.synthesize("ああ。") { timing -> timing.frames.map { 0L } }
            }
            val failure = IllegalStateException("callback failed")
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                it.synthesize("ああ。") { throw failure }
            })
            assertThrows(IllegalStateException::class.java) {
                it.synthesize("ああ。") { timing -> it.close(); timing.frames }
            }
            assertThrows(IllegalStateException::class.java) {
                it.synthesize("ああ。") { timing -> it.synthesize("こんにちは。"); timing.frames }
            }
            assertArrayEquals(baseline.pcm16, it.synthesize("ああ。", speed = 1.25f).pcm16)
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
