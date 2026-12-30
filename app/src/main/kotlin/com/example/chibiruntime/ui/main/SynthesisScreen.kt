package com.example.chibiruntime.ui.main

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.zhuolabs.chibi.tts.ChibiTts
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private val presets = linkedMapOf(
    "短い" to "おはようございます。",
    "ふつう" to "今日はいい天気ですね。少し早めに家を出て、駅まで歩いてみましょう。",
    "少し長い" to "雨が上がると、窓からやわらかな光が差し込みました。" +
        "駅までの道には小さな水たまりがいくつもあり、青空が映っています。" +
        "帰りには商店街のパン屋に寄って、明日の朝ごはんを買うつもりです。",
)

@Composable
fun SynthesisScreen() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val engine = rememberEngine<ChibiTts>(scope)
    var text by rememberSaveable { mutableStateOf(presets.values.first()) }
    var milliseconds by rememberSaveable { mutableStateOf<Long?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var playback by remember { mutableStateOf<Job?>(null) }

    var voices by remember { mutableStateOf(emptyList<String>()) }
    var selectedVoice by rememberSaveable { mutableStateOf<String?>(null) }
    var speed by rememberSaveable { mutableStateOf(1.0f) }
    var loadingModel by remember { mutableStateOf(false) }

    fun loadModel() {
        if (loadingModel) return
        loadingModel = true
        error = null
        scope.launch {
            try {
                voices = withContext(Dispatchers.IO) {
                    ChibiTts.load().also(engine::set).voices
                }
                if (selectedVoice !in voices) selectedVoice = voices.firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "モデルを読み込めませんでした。"
            } finally {
                loadingModel = false
            }
        }
    }

    LaunchedEffect(engine) { loadModel() }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Chibi Runtime", style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (label, sentence) ->
                    FilterChip(selected = text == sentence, onClick = { text = sentence }, label = { Text(label) })
                }
            }
            if (voices.isNotEmpty()) {
                Text("声", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    voices.forEach { voice ->
                        FilterChip(
                            selected = selectedVoice == voice,
                            onClick = { selectedVoice = voice },
                            label = { Text(voice) },
                        )
                    }
                }
                Text("速度  ${"%.2f".format(speed)}x")
                Slider(
                    value = speed,
                    onValueChange = { speed = it },
                    valueRange = 0.25f..4.0f,
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("読み上げる文章") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = text.isNotBlank() && playback == null && voices.isNotEmpty(),
                    onClick = {
                        val speaker = engine.get() ?: return@Button
                        val input = text
                        val voice = selectedVoice
                        milliseconds = null
                        error = null
                        playback = scope.launch {
                            var wav: File? = null
                            try {
                                status = "音声を合成中"
                                val (audio, elapsedMs) = withContext(Dispatchers.Default) {
                                    val start = TimeSource.Monotonic.markNow()
                                    val audio = speaker.synthesize(input, voice = voice, speed = speed)
                                    audio to start.elapsedNow().inWholeMilliseconds
                                }
                                milliseconds = elapsedMs
                                val file = File.createTempFile("chibi-", ".wav", context.cacheDir)
                                wav = file
                                withContext(Dispatchers.IO) { writeWav(file, audio) }
                                status = "再生中"
                                playWav(file)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "音声を再生できませんでした。"
                            } finally {
                                wav?.delete()
                                status = null
                                playback = null
                            }
                        }
                    },
                ) { Text("再生") }
                if (status == "再生中") {
                    Button(onClick = { playback?.cancel() }) { Text("停止") }
                }
            }
            if (loadingModel) {
                CircularProgressIndicator()
                Text("モデルを読み込み中")
            } else if (voices.isEmpty() && error != null) {
                Button(onClick = { loadModel() }) { Text("モデル読み込みを再試行") }
            }
            status?.let {
                if (it != "再生中") CircularProgressIndicator()
                Text(it)
            }
            milliseconds?.let { Text("合成時間  $it ms") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private fun writeWav(file: File, audio: ChibiTts.Audio) {
    val data = audio.pcm16
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(audio.sampleRate)
        .putInt(audio.sampleRate * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(data.size)
    file.outputStream().buffered().use {
        it.write(header.array())
        it.write(data)
    }
}

private suspend fun playWav(file: File) {
    val player = MediaPlayer()
    try {
        player.setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
        player.setDataSource(file.absolutePath)
        suspendCancellableCoroutine { continuation ->
            player.setOnPreparedListener { if (continuation.isActive) it.start() }
            player.setOnCompletionListener { if (continuation.isActive) continuation.resume(Unit) }
            player.setOnErrorListener { _, _, _ ->
                if (continuation.isActive) {
                    continuation.resumeWithException(IllegalStateException("音声を再生できませんでした。"))
                }
                true
            }
            player.prepareAsync()
        }
    } finally {
        player.release()
    }
}
