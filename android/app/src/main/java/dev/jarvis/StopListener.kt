package dev.jarvis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.zip.ZipInputStream

/** Foreground only. Playback never starts Android's general speech service. */
class StopListener(private val context: Context) {
    private val lock = Mutex()
    private var model: Model? = null

    // Serialize extraction, microphone ownership and model disposal across turns.
    private fun load(): Model {
        model?.let { return it }
        val base = context.noBackupFilesDir
        val root = File(base, "vosk-model-small-en-us-0.15")
        val ready = File(root, ".complete")
        if (!ready.exists()) {
            ZipInputStream(context.assets.open("stop.zip").buffered()).use { zip ->
                while (true) {
                    val item = zip.nextEntry ?: break
                    if (item.isDirectory) continue
                    val output = File(base, item.name)
                    require(output.canonicalPath.startsWith(root.canonicalPath + File.separator))
                    output.parentFile?.mkdirs()
                    output.outputStream().buffered().use { zip.copyTo(it) }
                }
            }
            ready.createNewFile()
        }
        return Model(root.absolutePath).also { model = it }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        lock.withLock { model?.close(); model = null }
    }

    suspend fun watch(ready: () -> Unit, partial: (String) -> Boolean): String =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                val speech = Recognizer(load(), 16000f)
                try {
                    ensureActive()
                    val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    check(min > 0)
                    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 2, 16000))
                    var echo: AcousticEchoCanceler? = null
                    try {
                        check(mic.state == AudioRecord.STATE_INITIALIZED)
                        echo = runCatching { AcousticEchoCanceler.create(mic.audioSessionId) }.getOrNull()
                        runCatching { echo?.enabled = true }
                        mic.startRecording()
                        check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                        withContext(Dispatchers.Main.immediate) { ready() }
                        decode(mic, speech, partial)
                    } finally {
                        runCatching { mic.stop() }
                        echo?.release()
                        mic.release()
                    }
                } finally { speech.close() }
            }
        }

    private suspend fun decode(mic: AudioRecord, speech: Recognizer, partial: (String) -> Boolean): String {
        val buffer = ShortArray(1280)
        var previous = ""
        var deadline = Long.MAX_VALUE
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = mic.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
            check(count >= 0)
            if (SystemClock.elapsedRealtime() >= deadline) return JSONObject(speech.finalResult).optString("text")
            if (count == 0) { delay(20); continue }
            if (speech.acceptWaveForm(buffer, count)) {
                val phrase = JSONObject(speech.result).optString("text")
                if (deadline != Long.MAX_VALUE || (phrase.isNotBlank() &&
                        withContext(Dispatchers.Main.immediate) { partial(phrase) })) return phrase
                previous = ""
            } else if (deadline == Long.MAX_VALUE) {
                val phrase = JSONObject(speech.partialResult).optString("partial")
                if (phrase != previous && phrase.isNotBlank()) {
                    previous = phrase
                    if (withContext(Dispatchers.Main.immediate) { partial(phrase) })
                        deadline = SystemClock.elapsedRealtime() + 6500
                }
            }
        }
    }
}
