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

    suspend fun watch(ready: () -> Unit, partial: (String) -> Boolean): String {
        var live = false
        repeat(2) { attempt ->
            try {
                return capture({ live = true; ready() }, partial)
            } catch (e: IllegalStateException) {
                if (live || attempt > 0) throw e
                // Give the previous Android dictation service time to release the mic.
                delay(250)
            }
        }
        error("Microphone unavailable")
    }

    private suspend fun capture(ready: () -> Unit, partial: (String) -> Boolean): String =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                val speech = Recognizer(load(), 16000f, STOP_GRAMMAR)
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
                        // Recording state alone doesn't guarantee a working audio stream.
                        val probe = ShortArray(320)
                        withTimeoutOrNull(1200L) {
                            while (true) {
                                val n = mic.read(probe, 0, probe.size, AudioRecord.READ_NON_BLOCKING)
                                check(n >= 0)
                                if (n > 0) break
                                delay(20)
                            }
                        } ?: error("No microphone frames")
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
        val window = StopWindow()
        var lastRead = SystemClock.elapsedRealtime()
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = mic.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
            check(count >= 0)
            if (count == 0) {
                check(SystemClock.elapsedRealtime() - lastRead < 2500)
                delay(20)
                continue
            }
            lastRead = SystemClock.elapsedRealtime()
            window.append(buffer, count)
            val endpoint = speech.acceptWaveForm(buffer, count)
            val words = if (endpoint) JSONObject(speech.result).optString("text")
                else JSONObject(speech.partialResult).optString("partial")
            val signal = stopSignal(words) ?: continue
            if (!withContext(Dispatchers.Main.immediate) { partial(signal) }) continue
            // Playback is now cancelled. Recover a possible same-breath question
            // from real audio with unrestricted recognition, never the keyword list.
            return followUp(mic, window.recent(), signal)
        }
    }

    private suspend fun followUp(mic: AudioRecord, recent: ShortArray, signal: String): String {
        val speech = Recognizer(load(), 16000f)
        try {
            val deadline = SystemClock.elapsedRealtime() + 6500
            val block = ShortArray(1280)
            var complete = speech.acceptWaveForm(recent, recent.size)
            while (!complete && SystemClock.elapsedRealtime() < deadline) {
                currentCoroutineContext().ensureActive()
                val n = mic.read(block, 0, block.size, AudioRecord.READ_NON_BLOCKING)
                if (n < 0) return signal
                if (n == 0) delay(20) else complete = speech.acceptWaveForm(block, n)
            }
            val final = JSONObject(if (complete) speech.result else speech.finalResult).optString("text")
            return if (interruption(final) != null) final else signal
        } finally { speech.close() }
    }
}
