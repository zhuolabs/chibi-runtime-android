package com.example.chibiruntime.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.zhuolabs.chibi.asr.ChibiAsr
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RecognitionScreen() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val stop = remember { AtomicBoolean() }
    var job by remember { mutableStateOf<Job?>(null) }
    var engine by remember { mutableStateOf<ChibiAsr?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var recording by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    var kana by rememberSaveable { mutableStateOf("") }
    var elapsed by rememberSaveable { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun startRecording() {
        if (job != null) return
        stop.set(false)
        recording = true
        text = null
        kana = ""
        elapsed = null
        error = null
        job = scope.launch {
            try {
                val audio = withContext(Dispatchers.IO) { recordPcm(stop) }
                recording = false
                if (audio.isEmpty()) {
                    error = "音声を録音できませんでした。"
                    return@launch
                }
                val recognizer = engine ?: run {
                    status = "モデルを読み込み中"
                    withContext(Dispatchers.IO) { ChibiAsr.load(context) }.also { engine = it }
                }
                status = "認識中"
                val (result, millis) = withContext(Dispatchers.Default) {
                    val start = TimeSource.Monotonic.markNow()
                    val result = recognizer.recognize(audio)
                    result to start.elapsedNow().inWholeMilliseconds
                }
                text = result.text
                kana = result.kana
                elapsed = millis
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                error = exception.message ?: "音声を認識できませんでした。"
            } finally {
                status = null
                recording = false
                job = null
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { job?.cancel() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else error = "録音するにはマイクの使用を許可してください。"
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("マイクに向かって日本語で話してください。録音は最大30秒です。")
            Button(
                enabled = recording || job == null,
                onClick = {
                    if (recording) {
                        stop.set(true)
                        recording = false
                    } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startRecording()
                    } else {
                        permission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
            ) { Text(if (recording) "録音を終了して認識" else "録音を開始") }
            if (recording) Text("録音中")
            status?.let { Text(it) }
            text?.let {
                Text(it.ifBlank { "音声を認識できませんでした。" }, style = MaterialTheme.typography.titleLarge)
                if (kana.isNotBlank()) Text(kana)
            }
            elapsed?.let { Text("認識時間  $it ms") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private suspend fun recordPcm(stop: AtomicBoolean): ByteArray {
    val sampleRate = ChibiAsr.SAMPLE_RATE
    val channel = AudioFormat.CHANNEL_IN_MONO
    val format = AudioFormat.ENCODING_PCM_16BIT
    val bufferSize = AudioRecord.getMinBufferSize(sampleRate, channel, format)
    check(bufferSize > 0) { "この端末では16 kHzで録音できません。" }
    val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channel, format, maxOf(bufferSize, 640))
    try {
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "マイクを初期化できませんでした。" }
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "録音を開始できませんでした。" }

        val pcm = ByteBuffer.allocate(30 * sampleRate * 2).order(ByteOrder.LITTLE_ENDIAN)
        val buffer = ShortArray(320)
        while (!stop.get() && pcm.hasRemaining()) {
            coroutineContext.ensureActive()
            val count = recorder.read(buffer, 0, minOf(buffer.size, pcm.remaining() / 2))
            check(count > 0) { "録音中にマイクから音声を読み込めませんでした。" }
            for (index in 0 until count) pcm.putShort(buffer[index])
        }
        return pcm.array().copyOf(pcm.position())
    } finally {
        recorder.release()
    }
}
