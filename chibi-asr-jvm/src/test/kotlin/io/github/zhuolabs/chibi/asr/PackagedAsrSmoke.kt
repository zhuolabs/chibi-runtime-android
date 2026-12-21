package io.github.zhuolabs.chibi.asr

import io.github.zhuolabs.chibi.tts.ChibiTts
import java.nio.ByteBuffer
import java.nio.ByteOrder

fun main() {
    val audio = ChibiTts.load().synthesize("今日はいい天気ですね。")
    val samples = ByteBuffer.wrap(audio.pcm16).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val count = samples.remaining() * ChibiAsr.SAMPLE_RATE / audio.sampleRate
    val pcm = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(count) { index ->
        pcm.putShort(samples[index * audio.sampleRate / ChibiAsr.SAMPLE_RATE])
    }
    val result = ChibiAsr.load().recognize(pcm.array())
    check("天気" in result.text && "テンキ" in result.kana) { "Unexpected recognition: $result" }
    println("Recognized from the packaged JAR: ${result.text} (${result.kana})")
}
