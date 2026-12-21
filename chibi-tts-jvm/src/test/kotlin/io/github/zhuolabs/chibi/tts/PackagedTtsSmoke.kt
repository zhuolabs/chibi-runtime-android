package io.github.zhuolabs.chibi.tts

fun main() {
    val audio = ChibiTts.load().synthesize("今日はいい天気ですね。")
    check(audio.sampleRate > 0)
    check(audio.pcm16.size % 2 == 0 && audio.pcm16.any { it != 0.toByte() })
    println("Synthesized ${audio.pcm16.size / 2} samples at ${audio.sampleRate} Hz from the packaged JAR")
}
